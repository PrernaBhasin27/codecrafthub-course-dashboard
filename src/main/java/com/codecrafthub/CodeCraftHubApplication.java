package com.codecrafthub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The entry point of the CodeCraftHub application.
 *
 * @SpringBootApplication does three things at once:
 *   1. Marks this as a configuration class.
 *   2. Turns on Spring Boot's auto-configuration (e.g. sets up the web server and Jackson).
 *   3. Scans this package (com.codecrafthub) and its sub-packages for classes annotated with
 *      @RestController, @Service, etc., and creates them for us automatically.
 *
 * That is why this class lives in the top-level package: everything else sits below it.
 */
@SpringBootApplication
public class CodeCraftHubApplication {

    public static void main(String[] args) {
        // Starts the embedded web server (Tomcat) on http://localhost:8080
        SpringApplication.run(CodeCraftHubApplication.class, args);
    }
}
