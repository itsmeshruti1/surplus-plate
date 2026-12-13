package org.rescue;

import java.awt.GraphicsEnvironment;
import java.net.URI;
import java.util.Arrays;
import java.util.Map;
import org.rescue.desktop.DesktopWindow;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class RescueApp {
    public static void main(String[] args) {
        var options=Arrays.asList(args);
        var remote=options.stream().filter(s->s.startsWith("--connect=")).findFirst();
        if(remote.isPresent()) {
            DesktopWindow.open(URI.create(remote.get().substring("--connect=".length())),()->{});
            return;
        }
        if(options.contains("--server") || (!options.contains("--desktop") && GraphicsEnvironment.isHeadless())) {
            SpringApplication.run(RescueApp.class,args);
            return;
        }
        SpringApplication application=new SpringApplication(RescueApp.class);
        application.setHeadless(false);
        application.setDefaultProperties(Map.of("server.address","127.0.0.1"));
        var context=(ServletWebServerApplicationContext)application.run(args);
        DesktopWindow.open(URI.create("http://127.0.0.1:"+context.getWebServer().getPort()),context::close);
    }
}
