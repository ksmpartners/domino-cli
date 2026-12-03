package com.ksm.domino.cli.command.project;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ksm.domino.cli.Domino;
import com.ksm.domino.cli.command.AbstractDominoCommand;

import picocli.CommandLine;
import picocli.CommandLine.ParentCommand;

/**
 * Uploads a local file into a Domino project's files using the Domino {@code /v1} file upload endpoint:
 * {@code PUT /v1/projects/{projectOwner}/{projectName}/{path}}.
 */
@CommandLine.Command(name = "upload-file", header = "%n@|green Uploads a local file to a project|@")
public class ProjectUploadFile extends AbstractDominoCommand {

    @ParentCommand
    private Project parent;

    private static final String NAME = "project upload-file";

    @CommandLine.Parameters(description = "@|blue Required Parameters:%nprojectOwner=hs12345%nprojectName=my-project%nfile=/local/path/to/data.csv%n%nOptional Parameters:%npath=folder/data.csv (destination in the project, defaults to the file name)|@")
    private final Map<String, String> parameters = new LinkedHashMap<>();

    @Override
    public void execute() throws Exception {
        String projectOwner = getRequiredParam(parameters, "projectOwner", NAME);
        String projectName = getRequiredParam(parameters, "projectName", NAME);
        Path file = Paths.get(getRequiredParam(parameters, "file", NAME));
        if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new IllegalArgumentException(
                        String.format("The file '%s' does not exist or is not readable when calling '%s'.", file, NAME));
        }

        String path = StringUtils.strip(parameters.getOrDefault("path", file.getFileName().toString()), "/");
        if (StringUtils.isBlank(path)) {
            throw new IllegalArgumentException(
                        String.format("The parameter 'path' must not be blank when calling '%s'.", NAME));
        }

        Domino domino = parent.domino;
        URI uri = buildUploadUri(domino.getDominoUrl(), projectOwner, projectName, path);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(domino.timeoutSeconds))
                    .PUT(HttpRequest.BodyPublishers.ofFile(file));
        domino.addDominoAuthorization().accept(builder);

        HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(domino.timeoutSeconds))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
        HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            throw new RuntimeException(String.format("%s call failed with: %d - %s", NAME, response.statusCode(),
                        StringUtils.defaultIfBlank(response.body(), "no response body")));
        }

        output(parseResponse(response.body()), domino);
    }

    /**
     * Builds the {@code /v1} upload URI. The configured Domino URL may carry a path prefix or the {@code /v4} API
     * base path used by the other commands, so only a trailing {@code /v4} is removed before appending {@code /v1}.
     */
    static URI buildUploadUri(String dominoUrl, String projectOwner, String projectName, String path) {
        String base = StringUtils.stripEnd(StringUtils.trim(dominoUrl), "/");
        base = Strings.CI.removeEnd(base, "/v4");
        String encodedPath = Arrays.stream(StringUtils.split(path, '/'))
                    .map(ProjectUploadFile::encodeSegment)
                    .collect(Collectors.joining("/"));
        return URI.create(String.format("%s/v1/projects/%s/%s/%s", base, encodeSegment(projectOwner),
                    encodeSegment(projectName), encodedPath));
    }

    private static String encodeSegment(String segment) {
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static Object parseResponse(String body) {
        if (StringUtils.isBlank(body)) {
            return null;
        }
        try {
            return new ObjectMapper().readValue(body, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception ex) {
            return body;
        }
    }
}
