//usr/bin/env jbang "$0" "$@" ; exit $?
//DEPS in.virit.ws:jbang-quarkus-starter:25.4.0-SNAPSHOT
//JAVAC_OPTIONS -parameters
//JAVA_OPTIONS -Djava.util.logging.manager=org.jboss.logmanager.LogManager

import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.Route;
import io.quarkus.runtime.Quarkus;

@Route
public class qualculator extends VerticalLayout {

    public static void main(String[] args) {
        Quarkus.run(args);
    }

    public qualculator() {
        add(new H1("Hello"));
    }
}