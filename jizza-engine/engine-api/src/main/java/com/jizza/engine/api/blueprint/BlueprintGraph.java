package com.jizza.engine.api.blueprint;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A blueprint's route (spec 4.2): nodes and the edges between them. A Choose path node holds its
 * cases in its config, and each edge leaving it names a case id or {@code else} in {@code branch},
 * as the workflow engine's Switch step does. {@code WorkflowGraph} itself is not reused: its nodes
 * are typed by an enum with no human stage.
 */
public record BlueprintGraph(List<Node> nodes, List<Edge> edges) {

  public static final String ELSE = "else";
  public static final String START_TARGET = "start";

  /** @param config the step's own settings; see {@link BlueprintCodec} for how a stage reads them */
  public record Node(String id, NodeKind kind, String label, JsonNode config) {
    public String name() { return label == null || label.isBlank() ? id : label; }
  }

  public record Edge(String from, String to, String branch) {}

  public BlueprintGraph {
    nodes = nodes == null ? List.of() : List.copyOf(nodes);
    edges = edges == null ? List.of() : List.copyOf(edges);
  }

  public Map<String, Node> byId() {
    return nodes.stream().collect(Collectors.toMap(Node::id, Function.identity(), (a, b) -> a,
        java.util.LinkedHashMap::new));
  }

  public List<Edge> out(String id) {
    return edges.stream().filter(e -> e.from().equals(id)).toList();
  }

  public List<Edge> in(String id) {
    return edges.stream().filter(e -> e.to().equals(id)).toList();
  }

  public Node start() {
    return nodes.stream().filter(n -> n.kind() == NodeKind.START).findFirst().orElse(null);
  }
}
