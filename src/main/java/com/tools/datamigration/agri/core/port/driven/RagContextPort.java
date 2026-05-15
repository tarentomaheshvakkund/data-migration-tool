package com.tools.datamigration.agri.core.port.driven;

/**
 * Outbound port for retrieving relevant context from a knowledge retrieval system
 * (e.g. a vector store or RAG engine) to augment Gemini prompts.
 *
 * <p>The core domain depends on this interface; the concrete adapter
 * ({@code VertexRagContextService}) lives in the adapter layer and implements it.
 * This inversion keeps the core free of infrastructure concerns.
 */
public interface RagContextPort {

    /**
     * Retrieves domain-relevant knowledge chunks for the given query and returns
     * them as a formatted string ready to inject into an LLM prompt.
     *
     * @param query the user's question or topic — used as the retrieval query
     * @return formatted context block, or empty string if RAG is disabled or unavailable
     */
    String retrieveContext(String query);
}
