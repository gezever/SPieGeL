package be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.jsonld.JsonLdContext.Definition;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the part of JSON-LD's contexts that SPieGeL supports, and refuses everything else. A
 * library would accept all of JSON-LD, and could fetch other contexts (NFR-SEC-06).
 */
final class ContextReader {

  /** Without the first, a name that is there twice would silently have its last meaning. */
  private static final JsonMapper JSON =
      JsonMapper.builder()
          .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .build();

  /** Not from Jena, whose vocabularies cannot be used before Jena itself has started. */
  private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";

  private static final String ID = "id";
  private static final String TYPE = "type";
  private static final String SET = "@set";
  private static final String LANGUAGE = "@language";

  private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}_][\\p{L}\\p{M}\\p{N}_.-]*");

  /** JSON-LD takes every name that starts with {@code _:} for a blank node. */
  private static final String BLANK_NODE = "_";

  /** An IRI that ends in one of these can be a prefix, according to JSON-LD 1.1. */
  private static final Pattern PREFIX_END = Pattern.compile("(?s).*[:/?#\\[\\]@]");

  private static final Pattern NOT_IN_IRI = Pattern.compile("[\\s\\p{Cntrl}<>\"{}|\\\\^`]");

  /** Schemes of IRIs without {@code //}, which look like prefixed names. */
  private static final Set<String> OPAQUE_SCHEMES = Set.of("urn", "mailto", "tel");

  private static final Set<String> HIERARCHICAL_SCHEMES = Set.of("http", "https", "ftp", "file");

  private final String text;
  private JsonNode entries;

  ContextReader(String text) {
    this.text = text;
  }

  /** Whether a prefix of a description can be one in a context. */
  static boolean canBePrefix(String name, String iri) {
    return NAME.matcher(name).matches()
        && !name.equals(ID)
        && !name.equals(TYPE)
        && !name.equals(BLANK_NODE)
        && !isScheme(name)
        && iri.contains("://")
        && !NOT_IN_IRI.matcher(iri).find();
  }

  private static boolean isScheme(String name) {
    return OPAQUE_SCHEMES.contains(name) || HIERARCHICAL_SCHEMES.contains(name);
  }

  JsonLdContext read() {
    JsonNode document;
    try {
      document = JSON.readTree(text);
    } catch (JacksonException e) {
      throw refused(
          "not valid JSON (line "
              + e.getLocation().getLineNr()
              + "): "
              + e.getOriginalMessage().lines().findFirst().orElse(""));
    }
    if (!document.isObject() || document.size() != 1 || !document.has("@context")) {
      throw refused("not an object with only '@context'");
    }
    entries = document.get("@context");
    if (!entries.isObject()) {
      throw refused("it refers to another context, which SPieGeL never fetches");
    }
    checkKeywordNames();
    Map<String, Definition> definitions = new LinkedHashMap<>();
    entries.forEachEntry(
        (name, value) -> {
          if (name.equals("@version")) {
            if (!value.isNumber() || value.doubleValue() != 1.1) {
              throw refused("'@version' must be 1.1");
            }
          } else if (name.startsWith("@")) {
            throw refused("'" + name + "' is not supported");
          } else if (!name.equals(ID) && !name.equals(TYPE)) {
            definitions.put(name, definition(name, value));
          }
        });
    return new JsonLdContext(definitions);
  }

  private void checkKeywordNames() {
    JsonNode id = entries.get(ID);
    if (id == null || !id.isString() || !id.stringValue().equals("@id")) {
      throw refused("'id' must be \"@id\"");
    }
    JsonNode type = entries.get(TYPE);
    if (type == null
        || !type.isObject()
        || type.size() != 2
        || !isText(type.get("@id"), "@type")
        || !containers(TYPE, type.get("@container")).equals(Set.of(SET))) {
      throw refused("'type' must be {\"@id\": \"@type\", \"@container\": \"@set\"}");
    }
  }

  private Definition definition(String name, JsonNode value) {
    if (!NAME.matcher(name).matches()) {
      throw refused("'" + name + "' is not a name of letters, digits, '_', '-' and '.'");
    }
    if (name.equals(BLANK_NODE)) {
      throw refused("'_' cannot be a name, because '_:' starts a blank node");
    }
    if (value.isObject()) {
      return predicate(name, value);
    }
    if (!value.isString()) {
      throw refused("'" + name + "' has no definition");
    }
    String iri = iri(name, value.stringValue(), new HashSet<>());
    if (!PREFIX_END.matcher(iri).matches()) {
      return new Definition.Name(iri);
    }
    if (isScheme(name)) {
      throw refused("'" + name + "' cannot be a prefix, because it is a common scheme");
    }
    return new Definition.Prefix(iri);
  }

  private Definition predicate(String name, JsonNode value) {
    for (String key : value.propertyNames()) {
      if (!Set.of("@id", "@type", "@container").contains(key)) {
        throw refused("'" + name + "' uses '" + key + "', which is not supported");
      }
    }
    if (!value.has("@id")) {
      throw refused("'" + name + "' has no '@id'");
    }
    String iri = iri(name, string(name, "@id", value), new HashSet<>());
    if (iri.equals(RDF + "type")) {
      throw refused("'" + name + "' stands for rdf:type, for which there is 'type'");
    }
    Set<String> containers =
        value.has("@container") ? containers(name, value.get("@container")) : Set.of();
    boolean language = containers.contains(LANGUAGE);
    if (language && value.has("@type")) {
      throw refused("'" + name + "' has both a type and the container '@language'");
    }
    ValueKind kind =
        language
            ? ValueKind.LANGUAGE
            : value.has("@type") ? kind(name, string(name, "@type", value)) : ValueKind.TEXT;
    return new Definition.Predicate(iri, kind, containers.contains(SET));
  }

  private ValueKind kind(String name, String type) {
    if (type.equals("@id")) {
      return ValueKind.LINK;
    }
    if (type.startsWith("@")) {
      throw refused("'" + name + "' has the type '" + type + "', which is not supported");
    }
    String datatype = iri(name, type, new HashSet<>());
    if (datatype.equals(RDF + "langString") || datatype.equals(RDF + "dirLangString")) {
      throw refused("'" + name + "' needs the container '@language' instead of the type " + type);
    }
    return ValueKind.datatype(datatype);
  }

  private Set<String> containers(String name, JsonNode value) {
    Set<String> containers = new LinkedHashSet<>();
    for (JsonNode container : value != null && value.isArray() ? value : List.of(orNull(value))) {
      if (!isText(container, SET) && !isText(container, LANGUAGE)) {
        throw refused(
            "'"
                + name
                + "' has the container "
                + (container.isString() ? "'" + container.stringValue() + "'" : container)
                + ", which is not supported");
      }
      containers.add(container.stringValue());
    }
    if (containers.isEmpty()) {
      throw refused("'" + name + "' has an empty container");
    }
    return containers;
  }

  private static JsonNode orNull(JsonNode value) {
    return value == null ? JSON.nullNode() : value;
  }

  private String string(String name, String key, JsonNode value) {
    JsonNode text = value.get(key);
    if (!text.isString()) {
      throw refused("the '" + key + "' of '" + name + "' is not text");
    }
    return text.stringValue();
  }

  private static boolean isText(JsonNode node, String text) {
    return node != null && node.isString() && node.stringValue().equals(text);
  }

  /**
   * Writes out an IRI or a prefixed name in full.
   *
   * @param name the name in whose definition it stands
   * @param open the prefixes that are being written out
   */
  private String iri(String name, String value, Set<String> open) {
    if (value.startsWith("@")) {
      throw refused("'" + name + "' cannot be another name for '" + value + "'");
    }
    int colon = value.indexOf(':');
    if (colon < 1) {
      throw refused(
          "'" + value + "', in the definition of '" + name + "', is not an IRI or a prefixed name");
    }
    if (NOT_IN_IRI.matcher(value).find()) {
      throw refused("'" + value + "', in the definition of '" + name + "', is not an IRI");
    }
    String prefix = value.substring(0, colon);
    if (value.startsWith("//", colon + 1) || OPAQUE_SCHEMES.contains(prefix)) {
      return value;
    }
    JsonNode definition = entries.get(prefix);
    if (definition == null) {
      throw refused(
          "the prefix '" + prefix + "', in the definition of '" + name + "', is not defined");
    }
    if (!open.add(prefix)) {
      throw refused("the prefix '" + prefix + "' is defined by itself");
    }
    String start = definition.isString() ? iri(prefix, definition.stringValue(), open) : "";
    if (!PREFIX_END.matcher(start).matches()) {
      throw refused("'" + prefix + "', in the definition of '" + name + "', is not a prefix");
    }
    return start + value.substring(colon + 1);
  }

  private static IllegalArgumentException refused(String reason) {
    return new IllegalArgumentException(reason);
  }
}
