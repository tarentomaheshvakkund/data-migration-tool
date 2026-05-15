package com.tools.datamigration.agri.adapter.driven;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.google.auth.oauth2.GoogleCredentials;
import com.tools.datamigration.agri.core.port.driven.RagContextPort;
import com.tools.datamigration.agri.infrastructure.AgriProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Calls the Vertex AI RAG Engine retrieveContexts REST API to fetch relevant
 * document chunks for a given query and returns them formatted for prompt injection.
 *
 * <p>Authentication uses Application Default Credentials (ADC) — the same credentials
 * already configured for Gemini (gcloud auth application-default login).
 *
 * <p>If the corpus name is not configured or RAG is disabled, returns an empty string
 * so callers continue without RAG transparently.
 */
@Slf4j
@Service
public class VertexRagContextService implements RagContextPort {

    private static final String CLOUD_PLATFORM_SCOPE =
            "https://www.googleapis.com/auth/cloud-platform";
    private static final String RAG_CONTEXT_HEADER =
            "\n\nUse the following verified agricultural knowledge to inform your answer:\n";

    private final AgriProperties agriProperties;
    private final RestClient restClient;

    public VertexRagContextService(AgriProperties agriProperties) {
        this.agriProperties = agriProperties;
        this.restClient = RestClient.create();
    }

    /**
     * Retrieves relevant agricultural knowledge chunks from the Vertex AI RAG corpus
     * and returns them as a formatted context block ready to inject into a Gemini prompt.
     *
     * @param query the user's question or farming topic
     * @return formatted context string, or empty string if RAG is disabled/unavailable
     */
    public String retrieveContext(String query) {
        AgriProperties.Rag rag = agriProperties.getRag();
        if (!rag.isEnabled() || rag.getCorpusName() == null || rag.getCorpusName().isBlank()) {
            return "";
        }
        try {
            String token = getAccessToken();
            String url = buildApiUrl(rag.getCorpusName());
            RagResponse response = callRagApi(url, token, rag, query);
            String context = formatContext(response);
            log.info("action=rag-retrieve status=ok chunksFound={} contextLength={}",
                    countChunks(response), context.length());
            return context;
        } catch (Exception e) {
            log.warn("action=rag-retrieve status=skipped reason={}", e.getMessage());
            return "";
        }
    }

    /**
     * Executes the Vertex AI RAG Engine retrieveContexts REST call.
     *
     * @param url   the API endpoint URL
     * @param token the OAuth2 bearer token
     * @param rag   the RAG configuration
     * @param query the user query text
     * @return the raw API response
     */
    private RagResponse callRagApi(String url, String token, AgriProperties.Rag rag, String query) {
        Map<String, Object> body = Map.of(
                "vertex_rag_store", Map.of(
                        "rag_resources", List.of(Map.of("rag_corpus", rag.getCorpusName())),
                        "similarity_top_k", rag.getTopK()
                ),
                "query", Map.of("text", query)
        );
        log.debug("action=rag-retrieve status=calling corpus={} topK={}", rag.getCorpusName(), rag.getTopK());
        return restClient.post()
                .uri(url)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(RagResponse.class);
    }

    private static int countChunks(RagResponse response) {
        if (response == null || response.contexts() == null || response.contexts().contexts() == null) {
            return 0;
        }
        return response.contexts().contexts().size();
    }

    private String getAccessToken() throws IOException {
        GoogleCredentials credentials = GoogleCredentials
                .getApplicationDefault()
                .createScoped(CLOUD_PLATFORM_SCOPE);
        credentials.refreshIfExpired();
        return credentials.getAccessToken().getTokenValue();
    }

    /**
     * Builds the retrieveContexts endpoint URL from the corpus resource name.
     * Corpus format: projects/{project}/locations/{location}/ragCorpora/{corpus-id}
     */
    private String buildApiUrl(String corpusName) {
        String[] parts = corpusName.split("/");
        if (parts.length < 4) {
            throw new IllegalArgumentException(
                    "Invalid RAG corpus name. Expected: projects/{project}/locations/{location}/ragCorpora/{id}. Got: " + corpusName);
        }
        String project = parts[1];
        String location = parts[3];
        return "https://" + location + "-aiplatform.googleapis.com/v1/projects/"
                + project + "/locations/" + location + ":retrieveContexts";
    }

    private String formatContext(RagResponse response) {
        if (response == null
                || response.contexts() == null
                || response.contexts().contexts() == null
                || response.contexts().contexts().isEmpty()) {
            return "";
        }

        StringBuilder sb = new StringBuilder(RAG_CONTEXT_HEADER);
        for (RagContext ctx : response.contexts().contexts()) {
            if (ctx.text() != null && !ctx.text().isBlank()) {
                sb.append("- ").append(ctx.text().strip()).append("\n");
            }
        }
        return sb.toString();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RagResponse(RagContexts contexts) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RagContexts(List<RagContext> contexts) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RagContext(String sourceDisplayName, String text, Double score) {}
}
