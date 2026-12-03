package com.ksm.domino.cli.command.project;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.ksm.domino.cli.AbstractCliTest;
import com.ksm.domino.cli.Domino;
import com.ksm.domino.cli.provider.OutputExceptionHandler;
import com.sun.net.httpserver.HttpServer;

import picocli.CommandLine;

public class ProjectUploadFileTest extends AbstractCliTest {

    private static final String RESPONSE = "{\"path\":\"data/my file.csv\",\"size\":11}";

    @TempDir
    Path tempDir;

    private HttpServer server;
    private final List<String> methods = new ArrayList<>();
    private final List<String> paths = new ArrayList<>();
    private final List<String> authorizations = new ArrayList<>();
    private final List<String> bodies = new ArrayList<>();
    private int responseStatus = 200;
    private final StringWriter err = new StringWriter();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            methods.add(exchange.getRequestMethod());
            paths.add(exchange.getRequestURI().getRawPath());
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = (responseStatus == 200 ? RESPONSE : "project not found").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(responseStatus, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private int execute(String url, String... commandArgs) {
        List<String> args = new ArrayList<>(List.of("-a", "test-token", "-u", url, "project", "upload-file"));
        args.addAll(List.of(commandArgs));
        CommandLine cl = new CommandLine(new Domino());
        cl.setExecutionExceptionHandler(new OutputExceptionHandler());
        cl.setErr(new PrintWriter(err, true));
        return cl.execute(args.toArray(new String[0]));
    }

    private String serverUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private Path writeFile(String name) throws IOException {
        return Files.writeString(tempDir.resolve(name), "a,b\n1,2\n", StandardCharsets.UTF_8);
    }

    @Test
    void uploadsFileContentsToProjectPath() throws IOException {
        // Arrange
        Path file = writeFile("local.csv");

        // Act
        int exitCode = execute(serverUrl(), "projectOwner=hs12345", "projectName=my-project",
                    "file=" + file, "path=/data/my file.csv");

        // Assert
        Assertions.assertEquals(0, exitCode, err.toString());
        Assertions.assertEquals(List.of("PUT"), methods);
        Assertions.assertEquals(List.of("/v1/projects/hs12345/my-project/data/my%20file.csv"), paths);
        Assertions.assertEquals(List.of("Bearer test-token"), authorizations);
        Assertions.assertEquals(List.of("a,b\n1,2\n"), bodies);
        String output = outputStreamCaptor.toString();
        Assertions.assertTrue(output.contains("\"path\" : \"data/my file.csv\""), output);
    }

    @Test
    void defaultsDestinationToFileNameAndStripsV4BasePath() throws IOException {
        // Arrange
        Path file = writeFile("results.csv");

        // Act
        int exitCode = execute(serverUrl() + "/v4/", "projectOwner=hs12345", "projectName=my-project",
                    "file=" + file);

        // Assert
        Assertions.assertEquals(0, exitCode, err.toString());
        Assertions.assertEquals(List.of("/v1/projects/hs12345/my-project/results.csv"), paths);
    }

    @Test
    void keepsPathPrefixOfDominoUrl() {
        Assertions.assertEquals("https://example.com/domino/v1/projects/o/p/a/b.txt",
                    ProjectUploadFile.buildUploadUri("https://example.com/domino", "o", "p", "a/b.txt").toString());
    }

    @Test
    void missingRequiredParameterFailsWithoutCallingDomino() throws IOException {
        // Arrange
        Path file = writeFile("local.csv");

        // Act
        int exitCode = execute(serverUrl(), "projectName=my-project", "file=" + file);

        // Assert
        Assertions.assertNotEquals(0, exitCode);
        Assertions.assertTrue(err.toString().contains("Missing the required parameter 'projectOwner'"), err.toString());
        Assertions.assertTrue(methods.isEmpty());
    }

    @Test
    void missingLocalFileFailsWithoutCallingDomino() {
        // Act
        int exitCode = execute(serverUrl(), "projectOwner=hs12345", "projectName=my-project",
                    "file=" + tempDir.resolve("does-not-exist.csv"));

        // Assert
        Assertions.assertNotEquals(0, exitCode);
        Assertions.assertTrue(err.toString().contains("does not exist or is not readable"), err.toString());
        Assertions.assertTrue(methods.isEmpty());
    }

    @Test
    void errorResponseFailsTheCommand() throws IOException {
        // Arrange
        Path file = writeFile("local.csv");
        responseStatus = 404;

        // Act
        int exitCode = execute(serverUrl(), "projectOwner=hs12345", "projectName=missing", "file=" + file);

        // Assert
        Assertions.assertNotEquals(0, exitCode);
        Assertions.assertTrue(err.toString().contains("404 - project not found"), err.toString());
    }
}
