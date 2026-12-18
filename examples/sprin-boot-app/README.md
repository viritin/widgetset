# Spring Boot example

Run the end-to-end smoke test with JDK 25+, Maven 3.9+ and JBang on your PATH:

```bash
cd examples/sprin-boot-app
jbang smoke.java
```

The script installs the widgetset from this checkout, builds the example's
executable JAR, and starts it on a random loopback port. It waits for HTTP
readiness, opens headless Chromium through Playwright, checks the rendered view
and grid, fills in a name, clicks **Say hello**, and checks the server-generated
greeting. Uncaught browser JavaScript errors also fail the test.

The application and browser are stopped on success or failure. A failed build,
startup, or browser assertion returns a nonzero exit code. Browser checks save
`target/playwright/screenshot.png` and `target/playwright/trace.zip`; server output
is in `target/playwright/application.log`.

Chromium is installed automatically on the first run. Linux machines also need
the [Playwright browser system dependencies](https://playwright.dev/java/docs/browsers#install-system-dependencies).
To use an existing Chromium/Chrome executable instead, set
`PLAYWRIGHT_CHROMIUM_EXECUTABLE` to its absolute path. Set `MVN` to a Maven
executable path if `mvn` is not on your PATH.

From the repository root, the equivalent command is:

```bash
jbang examples/sprin-boot-app/smoke.java examples/sprin-boot-app
```
