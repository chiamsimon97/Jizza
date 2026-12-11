package com.jizza.engine.knowledge.embedding;

import com.jizza.engine.api.knowledge.SearchByMeaning;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Supplies the configured embedding provider unless something else already provides one.
 *
 * <p>An autoconfiguration rather than a conditional {@code @Component}: conditions on scanned
 * components are evaluated as they are found, so whether the condition sees a competing bean
 * depends on scan order. Autoconfiguration is always evaluated last, which makes "a custom
 * provider wins" a guarantee instead of a coincidence.
 *
 * <p>{@code auto} decides once, at startup: vectors from different models are not comparable, so
 * the provider must not change under a running server. Stored vectors from another model are
 * re-embedded in the background (MemoryMaintenance), so a restart after installing Ollama is all it
 * takes to turn search by meaning on.
 */
@AutoConfiguration
@EnableConfigurationProperties(EmbeddingProperties.class)
public class EmbeddingAutoConfiguration {

  private static final Logger log = LoggerFactory.getLogger(EmbeddingAutoConfiguration.class);

  @Bean
  @ConditionalOnMissingBean(EmbeddingProvider.class)
  public EmbeddingProvider embeddingProvider(EmbeddingProperties props) {
    return switch (props.getProvider() == null ? "auto" : props.getProvider().trim()) {
      case "openai-compatible" -> new OpenAiCompatibleEmbeddingProvider(props.getOpenaiCompatible());
      case "local" -> new LocalHashingEmbeddingProvider();
      case "auto", "" -> auto(props.getOpenaiCompatible());
      default -> throw new IllegalStateException("Unknown jizza.embedding.provider '"
          + props.getProvider() + "'; use 'auto', 'local' or 'openai-compatible'");
    };
  }

  @Bean
  @ConditionalOnMissingBean(SearchByMeaning.class)
  public SearchByMeaning searchByMeaning(EmbeddingProvider provider, EmbeddingProperties props) {
    return () -> status(provider, props);
  }

  static SearchByMeaning.Status status(EmbeddingProvider provider, EmbeddingProperties props) {
    if (provider.semantic()) {
      String model = provider instanceof OpenAiCompatibleEmbeddingProvider o
          ? o.model() : provider.id();
      return new SearchByMeaning.Status(true, model,
          "Memory and notes are found by meaning, so different words for the same thing match.");
    }
    String endpoint = props.getOpenaiCompatible().getBaseUrl();
    return new SearchByMeaning.Status(false, "word matching",
        "local".equals(props.getProvider())
            ? "Search by meaning is switched off on this server (jizza.embedding.provider=local)."
            : "No embedding model answered at " + endpoint + " when the server started. Install "
              + "Ollama, run 'ollama pull " + props.getOpenaiCompatible().getModel()
              + "', then restart Jizza.");
  }

  /** The semantic endpoint when it answers a test call now, otherwise offline word matching. */
  static EmbeddingProvider auto(EmbeddingProperties.OpenAiCompatible config) {
    EmbeddingProperties.OpenAiCompatible probeConfig = new EmbeddingProperties.OpenAiCompatible();
    probeConfig.setBaseUrl(config.getBaseUrl());
    probeConfig.setApiKey(config.getApiKey());
    probeConfig.setModel(config.getModel());
    probeConfig.setDimensions(config.getDimensions());
    probeConfig.setTimeout(config.getProbeTimeout());
    try {
      new OpenAiCompatibleEmbeddingProvider(probeConfig).embed("ping");
      log.info("Search by meaning is on: {} at {}", config.getModel(), config.getBaseUrl());
      return new OpenAiCompatibleEmbeddingProvider(config);
    } catch (RuntimeException e) {
      log.info("Search by meaning is off ({}); using word matching", e.getMessage());
      return new LocalHashingEmbeddingProvider();
    }
  }
}
