///usr/bin/env jbang "$0" "$@" ; exit $?
//JAVA 25+
//DEPS com.microsoft.playwright:playwright:1.65.2

import com.microsoft.playwright.*;
import com.microsoft.playwright.options.AriaRole;
import static com.microsoft.playwright.assertions.PlaywrightAssertions.*;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Run from this directory: jbang smoke.java */
public class smoke {
    static final String JAVA = Path.of(System.getProperty("java.home"), "bin", "java").toString();

    public static void main(String... args) throws Exception {
        if (args.length > 1) {
            throw new IllegalArgumentException("Usage: jbang smoke.java [example-directory]");
        }
        Path project = Path.of(args.length == 0 ? "." : args[0]).toAbsolutePath().normalize();
        Path root = project.resolve("../..").normalize();
        if (!Files.isRegularFile(project.resolve("pom.xml")) || !Files.isDirectory(root.resolve("core"))) {
            throw new IllegalArgumentException("Run from examples/sprin-boot-app or pass its directory as an argument.");
        }
        String mvn = System.getenv().getOrDefault("MVN", "mvn");
        // Install this checkout's widgetset, so a clean Maven cache also works.
        run(root, mvn, "-B", "-ntp", "install");
        run(project, mvn, "-B", "-ntp", "clean", "package");

        Path jar;
        try (var files = Files.list(project.resolve("target"))) {
            var jars = files.filter(p -> p.getFileName().toString().endsWith(".jar"))
                    .filter(p -> !p.getFileName().toString().matches(".*-(sources|javadoc)\\.jar"))
                    .toList();
            if (jars.size() != 1) {
                throw new IllegalStateException("Expected one application JAR, found " + jars);
            }
            jar = jars.getFirst();
        }

        Path output = Files.createDirectories(project.resolve("target/playwright"));
        Path log = output.resolve("application.log");
        Process server = new ProcessBuilder(JAVA, "-jar", jar.toString(),
                "--server.address=127.0.0.1", "--server.port=0",
                "--spring.output.ansi.enabled=never", "--vaadin.launch-browser=false")
                .directory(project.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        Thread shutdown = new Thread(() -> stop(server));
        Runtime.getRuntime().addShutdownHook(shutdown);
        try {
            String url = awaitServer(server, log);
            checkBrowser(project, url, output);
            System.out.println("PASS: packaged JAR rendered the view and handled the greeting click.");
        } catch (Exception | AssertionError failure) {
            System.err.println("FAIL: diagnostics in " + output);
            System.err.println(Files.readString(log));
            throw failure;
        } finally {
            stop(server);
            Runtime.getRuntime().removeShutdownHook(shutdown);
        }
    }

    static void checkBrowser(Path project, String url, Path output) throws Exception {
        String executable = System.getenv("PLAYWRIGHT_CHROMIUM_EXECUTABLE");
        if (executable == null || executable.isBlank()) {
            // Install only Chromium, using the exact version required by Playwright.
            run(project, JAVA, "-cp", System.getProperty("java.class.path"),
                    "com.microsoft.playwright.CLI", "install", "chromium");
        }
        var options = new BrowserType.LaunchOptions().setHeadless(true);
        if (executable != null && !executable.isBlank()) {
            options.setExecutablePath(Path.of(executable));
        }
        try (Playwright playwright = Playwright.create(new Playwright.CreateOptions()
                .setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
             Browser browser = playwright.chromium().launch(options);
             BrowserContext context = browser.newContext()) {
            context.tracing().start(new Tracing.StartOptions().setScreenshots(true).setSnapshots(true));
            Page page = context.newPage();
            page.setDefaultTimeout(30_000);
            setDefaultAssertionTimeout(30_000);
            List<String> errors = new ArrayList<>();
            page.onPageError(errors::add);
            try {
                Response response = page.navigate(url);
                if (response == null || response.status() != 200) {
                    throw new AssertionError("Application did not return HTTP 200");
                }
                assertThat(page.getByText("It works!?")).isVisible();
                assertThat(page.locator("vaadin-grid")).isVisible();
                var name = page.getByRole(AriaRole.TEXTBOX, new Page.GetByRoleOptions().setName("Enter your name"));
                assertThat(name).isVisible();
                name.fill("Playwright");
                page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Say hello")).click();
                assertThat(page.getByText("Hello, Playwright", new Page.GetByTextOptions().setExact(true))).isVisible();
                if (!errors.isEmpty()) {
                    throw new AssertionError("Browser JavaScript errors: " + errors);
                }
            } finally {
                // Preserve browser evidence on both success and assertion failure.
                try {
                    page.screenshot(new Page.ScreenshotOptions().setPath(output.resolve("screenshot.png")).setFullPage(true));
                    context.tracing().stop(new Tracing.StopOptions().setPath(output.resolve("trace.zip")));
                } catch (RuntimeException diagnosticFailure) {
                    System.err.println("Could not save browser diagnostics: " + diagnosticFailure);
                }
            }
        }
    }

    static String awaitServer(Process server, Path log) throws Exception {
        var portPattern = Pattern.compile("Tomcat started on port (\\d+)");
        long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()) {
            while (System.nanoTime() < deadline) {
                if (!server.isAlive()) {
                    throw new IllegalStateException("Application exited with code " + server.exitValue());
                }
                var match = portPattern.matcher(Files.readString(log));
                if (match.find()) {
                    String url = "http://127.0.0.1:" + match.group(1) + "/";
                    try {
                        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(2)).build();
                        if (http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200) {
                            return url;
                        }
                    } catch (IOException notReady) {
                        // The log message can precede the first successful HTTP request.
                    }
                }
                Thread.sleep(200);
            }
        }
        throw new IllegalStateException("Application did not become ready within 90 seconds");
    }

    static void run(Path directory, String... command) throws Exception {
        System.out.println("Running in " + directory + ": " + String.join(" ", command));
        Process process = new ProcessBuilder(command).directory(directory.toFile()).inheritIO().start();
        Thread shutdown = new Thread(() -> stop(process));
        Runtime.getRuntime().addShutdownHook(shutdown);
        try {
            if (!process.waitFor(10, TimeUnit.MINUTES)) {
                throw new IllegalStateException("Command timed out: " + Arrays.toString(command));
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException("Command failed (" + process.exitValue() + "): " + Arrays.toString(command));
            }
        } finally {
            stop(process);
            Runtime.getRuntime().removeShutdownHook(shutdown);
        }
    }

    static void stop(Process process) {
        var children = process.descendants().toList();
        children.forEach(ProcessHandle::destroy);
        process.destroy();
        try {
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException interrupted) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
        } finally {
            children.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);
        }
    }
}
