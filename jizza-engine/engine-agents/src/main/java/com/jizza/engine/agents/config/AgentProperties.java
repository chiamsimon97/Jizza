package com.jizza.engine.agents.config;

import com.jizza.engine.api.enums.ModelTier;
import java.time.Duration;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Agent runtime configuration. Model strings are configuration, never literals, so the routing
 * model can stay cheap and the hard-task model can change without a code edit (R49).
 */
@ConfigurationProperties(prefix = "jizza.agents")
public class AgentProperties {

  private final Anthropic anthropic = new Anthropic();
  private final Loop loop = new Loop();
  private final Budget budget = new Budget();
  private final Teams teams = new Teams();
  private final Routing routing = new Routing();

  /** Model string per tier, e.g. {@code routing: claude-haiku-...}. */
  private Map<ModelTier, String> models = new EnumMap<>(ModelTier.class);

  /** Cost per million tokens, keyed by model string, used for budgets and reporting. */
  private Map<String, ModelPrice> pricing = new HashMap<>();

  /**
   * The price charged for a platform model missing from {@link #pricing}: on the high side, so a
   * model nobody priced is not free against the budget. Null charges such a model nothing.
   */
  private ModelPrice unpricedModel = ModelPrice.of(5.0, 25.0);

  public ModelPrice getUnpricedModel() { return unpricedModel; }
  public void setUnpricedModel(ModelPrice v) { this.unpricedModel = v; }

  /**
   * Whether a person's own AI server may be on this machine or the local network (Ollama, LM
   * Studio). Link-local and cloud-metadata addresses are refused either way. Turn off wherever
   * people other than the machine's owner can sign in, since the server fetches the address.
   */
  private boolean allowLocalProviders = true;

  public boolean isAllowLocalProviders() { return allowLocalProviders; }
  public void setAllowLocalProviders(boolean allowLocalProviders) { this.allowLocalProviders = allowLocalProviders; }

  public static class Anthropic {
    private String baseUrl = "https://api.anthropic.com";
    private String apiKey;
    private String version = "2023-06-01";
    private Duration timeout = Duration.ofSeconds(120);
    private int maxOutputTokens = 16_000;
    private final Retry retry = new Retry();
    private final Caching caching = new Caching();
    private final ToolSearch toolSearch = new ToolSearch();
    private final InlineContext inlineContext = new InlineContext();
    private final Web web = new Web();
    /**
     * How hard each tier thinks: low, medium, high, xhigh or max. Blank leaves the model's own
     * default. Sent only to models in {@link #effortModels}, since older ones reject it.
     */
    private Map<ModelTier, String> effort = new EnumMap<>(ModelTier.class);
    /** Model name prefixes that accept an effort level. */
    private java.util.List<String> effortModels = new java.util.ArrayList<>(java.util.List.of(
        "claude-opus-4-6", "claude-opus-4-7", "claude-opus-4-8", "claude-opus-5",
        "claude-sonnet-4-6", "claude-sonnet-5", "claude-haiku-5", "claude-fable", "claude-mythos"));

    public Retry getRetry() { return retry; }
    public Caching getCaching() { return caching; }
    public ToolSearch getToolSearch() { return toolSearch; }
    public InlineContext getInlineContext() { return inlineContext; }
    public Web getWeb() { return web; }
    public Map<ModelTier, String> getEffort() { return effort; }
    public void setEffort(Map<ModelTier, String> v) { this.effort = v; }
    public java.util.List<String> getEffortModels() { return effortModels; }
    public void setEffortModels(java.util.List<String> v) { this.effortModels = v; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String v) { this.baseUrl = v; }
    public String getApiKey() { return apiKey; }
    public void setApiKey(String v) { this.apiKey = v; }
    public String getVersion() { return version; }
    public void setVersion(String v) { this.version = v; }
    public Duration getTimeout() { return timeout; }
    public void setTimeout(Duration v) { this.timeout = v; }
    public int getMaxOutputTokens() { return maxOutputTokens; }
    public void setMaxOutputTokens(int v) { this.maxOutputTokens = v; }
  }

  /**
   * How a model call that failed for a passing reason is tried again: rate limited, overloaded, a
   * provider error or a dropped connection. A request the provider rejected is never repeated.
   */
  public static class Retry {
    /** Attempts in all, the first one included; 1 turns retrying off. */
    private int maxAttempts = 4;
    /** Wait before the first retry; each retry after doubles it, with jitter. */
    private Duration initialBackoff = Duration.ofSeconds(1);
    /** No computed wait is longer than this. */
    private Duration maxBackoff = Duration.ofSeconds(20);
    /** A provider asking to wait longer than this ends the call rather than holding the turn. */
    private Duration maxRetryAfter = Duration.ofSeconds(60);

    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int v) { this.maxAttempts = v; }
    public Duration getInitialBackoff() { return initialBackoff; }
    public void setInitialBackoff(Duration v) { this.initialBackoff = v; }
    public Duration getMaxBackoff() { return maxBackoff; }
    public void setMaxBackoff(Duration v) { this.maxBackoff = v; }
    public Duration getMaxRetryAfter() { return maxRetryAfter; }
    public void setMaxRetryAfter(Duration v) { this.maxRetryAfter = v; }
  }

  /**
   * Prompt caching. The tool definitions and an agent's own instructions are the same on every
   * call, so they are marked for the provider to keep; inside a tool loop the growing conversation
   * is cached too, because the next round resends all of it.
   */
  public static class Caching {
    private boolean enabled = true;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean v) { this.enabled = v; }
  }

  /**
   * Tools found by search. Tools a provider marks deferrable (each paired device's actions, MCP
   * servers' tools) are left out of the request up front once together they are large enough to be
   * worth it, and the model finds the ones a request needs with the provider's tool search. Below
   * the threshold every tool is sent as before, since a search would only add a step.
   */
  public static class ToolSearch {
    private boolean enabled = true;
    /** Deferrable tools are deferred once their definitions add up to this many characters. */
    private int minChars = 30_000;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean v) { this.enabled = v; }
    public int getMinChars() { return minChars; }
    public void setMinChars(int v) { this.minChars = v; }
  }

  /**
   * The provider's own web search and page reader. Agents use them unless the user turned web
   * access off for one; the sites listed here are never searched or read.
   */
  public static class Web {
    private boolean enabled = true;
    /** Searches one reply may run, and pages it may read. */
    private int maxSearches = 5;
    private int maxFetches = 5;
    /** How much of a page the model reads, in tokens, so one long page cannot fill a turn. */
    private int maxPageTokens = 20_000;
    /** Sites never searched or read, as plain host names (subdomains included). */
    private java.util.List<String> blockedDomains = new java.util.ArrayList<>();
    /** Model name prefixes that take the newer tools, which filter what they read before reading it. */
    private java.util.List<String> filteringModels = new java.util.ArrayList<>(java.util.List.of(
        "claude-opus-4-6", "claude-opus-4-7", "claude-opus-4-8", "claude-opus-5",
        "claude-sonnet-4-6", "claude-sonnet-5", "claude-fable", "claude-mythos"));

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean v) { this.enabled = v; }
    public int getMaxSearches() { return maxSearches; }
    public void setMaxSearches(int v) { this.maxSearches = v; }
    public int getMaxFetches() { return maxFetches; }
    public void setMaxFetches(int v) { this.maxFetches = v; }
    public int getMaxPageTokens() { return maxPageTokens; }
    public void setMaxPageTokens(int v) { this.maxPageTokens = v; }
    public java.util.List<String> getBlockedDomains() { return blockedDomains; }
    public void setBlockedDomains(java.util.List<String> v) { this.blockedDomains = v; }
    public java.util.List<String> getFilteringModels() { return filteringModels; }
    public void setFilteringModels(java.util.List<String> v) { this.filteringModels = v; }
  }

  /**
   * Where the context that changes from turn to turn goes (what is remembered for this request,
   * the workspace summary, a thread's guide). Sent before the conversation, any change to it means
   * the whole conversation is paid for again; sent as a system note after the person's message, the
   * conversation before it is read from the provider's cache. Only models that accept a system note
   * inside the conversation get it there; the others keep it with the instructions.
   */
  public static class InlineContext {
    private boolean enabled = true;
    /** Model name prefixes that accept a system note inside the conversation. */
    private java.util.List<String> models = new java.util.ArrayList<>(java.util.List.of(
        "claude-opus-4-8", "claude-opus-5", "claude-sonnet-5-5", "claude-haiku-5",
        "claude-fable", "claude-mythos"));

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean v) { this.enabled = v; }
    public java.util.List<String> getModels() { return models; }
    public void setModels(java.util.List<String> v) { this.models = v; }
  }

  /** True when {@code model} starts with one of {@code prefixes}. */
  public static boolean matches(String model, java.util.List<String> prefixes) {
    if (model == null || prefixes == null) return false;
    for (String prefix : prefixes) {
      if (prefix != null && !prefix.isBlank() && model.startsWith(prefix.trim())) return true;
    }
    return false;
  }

  public static class Loop {
    /** Hard cap on tool-use rounds in a single turn, so a confused model cannot spin (R16). */
    private int maxToolIterations = 8;
    /** Cap on tokens across one run. */
    private int maxTokensPerRun = 120_000;
    /** Truncation limit applied to any tool output before it re-enters the model context. */
    private int maxToolResultChars = 20_000;

    public int getMaxToolIterations() { return maxToolIterations; }
    public void setMaxToolIterations(int v) { this.maxToolIterations = v; }
    public int getMaxTokensPerRun() { return maxTokensPerRun; }
    public void setMaxTokensPerRun(int v) { this.maxTokensPerRun = v; }
    public int getMaxToolResultChars() { return maxToolResultChars; }
    public void setMaxToolResultChars(int v) { this.maxToolResultChars = v; }

    /** Notice an agent repeating itself (see LoopGuard): tell it at the notice count, stop it after. */
    private boolean loopGuard = true;
    private int repeatNotice = 3;
    private int repeatStop = 4;

    public boolean isLoopGuard() { return loopGuard; }
    public void setLoopGuard(boolean v) { this.loopGuard = v; }
    public int getRepeatNotice() { return repeatNotice; }
    public void setRepeatNotice(int v) { this.repeatNotice = v; }
    public int getRepeatStop() { return repeatStop; }
    public void setRepeatStop(int v) { this.repeatStop = v; }
  }

  /**
   * Cheap routing for Jizza's own turns. A quick call on the routing model sorts each message into
   * simple (a greeting, a short question, a hand-off to one specialist) or not; simple turns run on
   * the routing model and the rest on the standard one. Specialists keep their own tier either way.
   */
  public static class Routing {
    private boolean enabled = true;
    /** Messages longer than this skip the check and go to the standard model. */
    private int maxSimpleChars = 600;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean v) { this.enabled = v; }
    public int getMaxSimpleChars() { return maxSimpleChars; }
    public void setMaxSimpleChars(int v) { this.maxSimpleChars = v; }
  }

  /** Limits on one request as it travels down a team, so a deep team cannot run away. */
  public static class Teams {
    /** Agent runs one request may start across the whole team, the first one included. */
    private int maxRunsPerRequest = 20;
    /** Tokens one request may spend across the whole team. */
    private int maxTokensPerRequest = 600_000;
    /** Levels below the first agent a hand-off may reach. */
    private int maxDepth = 4;
    /** Reports a manager works with at once when it hands work to several. */
    private int maxParallel = 4;

    public int getMaxRunsPerRequest() { return maxRunsPerRequest; }
    public void setMaxRunsPerRequest(int v) { this.maxRunsPerRequest = v; }
    public int getMaxTokensPerRequest() { return maxTokensPerRequest; }
    public void setMaxTokensPerRequest(int v) { this.maxTokensPerRequest = v; }
    public int getMaxDepth() { return maxDepth; }
    public void setMaxDepth(int v) { this.maxDepth = v; }
    public int getMaxParallel() { return maxParallel; }
    public void setMaxParallel(int v) { this.maxParallel = v; }
  }

  public static class Budget {
    /** Spend ceiling per rolling window; zero disables the ceiling. */
    private double perWindowUnits = 5.0;
    private Duration window = Duration.ofDays(1);

    public double getPerWindowUnits() { return perWindowUnits; }
    public void setPerWindowUnits(double v) { this.perWindowUnits = v; }
    public Duration getWindow() { return window; }
    public void setWindow(Duration v) { this.window = v; }
  }

  public static class ModelPrice {
    private double inputPerMillion;
    private double outputPerMillion;
    /** Price of a cache read as a share of the input price. */
    private double cacheReadMultiplier = 0.1;
    /** Price of a cache write as a share of the input price (the five-minute cache). */
    private double cacheWriteMultiplier = 1.25;

    public double getCacheReadMultiplier() { return cacheReadMultiplier; }
    public void setCacheReadMultiplier(double v) { this.cacheReadMultiplier = v; }
    public double getCacheWriteMultiplier() { return cacheWriteMultiplier; }
    public void setCacheWriteMultiplier(double v) { this.cacheWriteMultiplier = v; }
    static ModelPrice of(double inputPerMillion, double outputPerMillion) {
      ModelPrice p = new ModelPrice();
      p.inputPerMillion = inputPerMillion;
      p.outputPerMillion = outputPerMillion;
      return p;
    }

    public double getInputPerMillion() { return inputPerMillion; }
    public void setInputPerMillion(double v) { this.inputPerMillion = v; }
    public double getOutputPerMillion() { return outputPerMillion; }
    public void setOutputPerMillion(double v) { this.outputPerMillion = v; }
  }

  public Anthropic getAnthropic() { return anthropic; }
  public Loop getLoop() { return loop; }
  public Routing getRouting() { return routing; }

  public Teams getTeams() { return teams; }
  public Budget getBudget() { return budget; }
  public Map<ModelTier, String> getModels() { return models; }
  public void setModels(Map<ModelTier, String> v) { this.models = v; }
  public Map<String, ModelPrice> getPricing() { return pricing; }
  public void setPricing(Map<String, ModelPrice> v) { this.pricing = v; }
}
