package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import be.vlaanderen.omgeving.spiegel.model.QueryForm;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException;
import be.vlaanderen.omgeving.spiegel.model.exception.InvalidQueryException.Reason;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.jena.query.Query;
import org.apache.jena.query.QueryException;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.QueryParseException;
import org.apache.jena.query.Syntax;
import org.apache.jena.sparql.lang.sparql_11.javacc.JavaCharStream;
import org.apache.jena.sparql.lang.sparql_11.javacc.SPARQLParser11Constants;
import org.apache.jena.sparql.lang.sparql_11.javacc.SPARQLParser11TokenManager;
import org.apache.jena.sparql.lang.sparql_11.javacc.Token;
import org.apache.jena.sparql.lang.sparql_11.javacc.TokenMgrError;

/**
 * Decides whether a caller's query may run (ADR 0011): it has to be a query in SPARQL 1.1, without
 * {@code SERVICE}.
 *
 * <p>It looks for {@code SERVICE} among the tokens, with the tokenizer of the parser that also has
 * to accept the query. The algebra does not have all of them: Jena leaves out those in {@code ORDER
 * BY} and in an aggregate when it is walked.
 */
final class QueryCheck {

  /** In characters. Checking takes about 0.1 ms per thousand. */
  static final int MAX_LENGTH = 100_000;

  /** How deep brackets may be nested. Jena's parser runs out of stack somewhere below 1,000. */
  static final int MAX_DEPTH = 200;

  /** An escape for a character of ASCII, in one of the two notations of SPARQL. */
  private static final Pattern ASCII_ESCAPE =
      Pattern.compile("\\\\(?:u00|U000000)([0-7][0-9A-Fa-f])");

  /**
   * The scheme of what relative IRIs are relative to while a query is checked. Without a base, Jena
   * takes the folder in which SPieGeL runs, which is nobody's business.
   */
  private static final String RELATIVE = "spiegel-relative:";

  private static final String BASE = RELATIVE + "//base/";

  private static final Pattern PREFIX =
      Pattern.compile("(?:\\p{L}(?:[\\w\\p{L}.-]*[\\w\\p{L}-])?)?");

  private static final Pattern LEXICAL_ERROR =
      Pattern.compile("^Lexical error at line (\\d+), column (\\d+)");

  private static final Set<Integer> OPENING =
      Set.of(
          SPARQLParser11Constants.LPAREN,
          SPARQLParser11Constants.LBRACE,
          SPARQLParser11Constants.LBRACKET);

  private static final Set<Integer> CLOSING =
      Set.of(
          SPARQLParser11Constants.RPAREN,
          SPARQLParser11Constants.RBRACE,
          SPARQLParser11Constants.RBRACKET);

  private static final Set<Integer> FORMS =
      Set.of(
          SPARQLParser11Constants.SELECT,
          SPARQLParser11Constants.ASK,
          SPARQLParser11Constants.CONSTRUCT,
          SPARQLParser11Constants.DESCRIBE);

  private static final Set<Integer> UPDATES =
      Set.of(
          SPARQLParser11Constants.INSERT,
          SPARQLParser11Constants.INSERT_DATA,
          SPARQLParser11Constants.DELETE,
          SPARQLParser11Constants.DELETE_DATA,
          SPARQLParser11Constants.DELETE_WHERE,
          SPARQLParser11Constants.WITH,
          SPARQLParser11Constants.LOAD,
          SPARQLParser11Constants.CLEAR,
          SPARQLParser11Constants.DROP,
          SPARQLParser11Constants.CREATE,
          SPARQLParser11Constants.ADD,
          SPARQLParser11Constants.MOVE,
          SPARQLParser11Constants.COPY);

  /**
   * A query that may run.
   *
   * @param text the query as the caller wrote it, with the declarations that were missing
   * @param prefixes the namespaces of the prefixes that it uses, without those that are relative to
   *     an address that only the data source knows
   */
  record CheckedQuery(String text, QueryForm form, Map<String, String> prefixes) {}

  private final Map<String, String> prefixes;

  /**
   * @param prefixes the namespaces of the prefixes that a query may use without declaring them
   */
  QueryCheck(Map<String, String> prefixes) {
    // What cannot be a prefix in a query cannot be used in one either
    this.prefixes =
        prefixes.entrySet().stream()
            .filter(entry -> PREFIX.matcher(entry.getKey()).matches())
            .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  /**
   * Checks a query.
   *
   * @throws InvalidQueryException if it may not run
   */
  CheckedQuery check(String text) {
    if (text.length() > MAX_LENGTH) {
      throw new InvalidQueryException(Reason.TOO_LONG);
    }
    List<Token> tokens = tokens(text);
    checkDepth(tokens);
    Query query = parse(text, tokens);
    for (Token token : tokens) {
      if (token.kind == SPARQLParser11Constants.SERVICE) {
        throw new InvalidQueryException(Reason.SERVICE, token.beginLine, token.beginColumn);
      }
    }
    if (hidesService(text)) {
      throw new InvalidQueryException(Reason.SERVICE);
    }
    Prefixes found = Prefixes.in(tokens);
    Map<String, String> used = new HashMap<>();
    StringBuilder missing = new StringBuilder();
    for (String prefix : found.used()) {
      String namespace = query.getPrefix(prefix);
      if (!namespace.startsWith(RELATIVE)) {
        used.put(prefix, namespace);
      }
      if (!found.declared().contains(prefix)) {
        missing.append("PREFIX %s: <%s> ".formatted(prefix, prefixes.get(prefix)));
      }
    }
    return new CheckedQuery(
        missing.isEmpty() ? text : insert(text, tokens, missing), form(query), Map.copyOf(used));
  }

  private static void checkDepth(List<Token> tokens) {
    int depth = 0;
    for (Token token : tokens) {
      if (OPENING.contains(token.kind) && ++depth > MAX_DEPTH) {
        throw new InvalidQueryException(Reason.TOO_DEEP, token.beginLine, token.beginColumn);
      }
      if (CLOSING.contains(token.kind)) {
        depth--;
      }
    }
  }

  /**
   * Whether a data source could read a {@code SERVICE} where Jena reads something else. An escape
   * can stand for a letter, or for the end of a text or a comment, and products differ in where
   * they look for escapes. So with such an escape, the word may not be in the query at all.
   */
  private static boolean hidesService(String text) {
    Matcher escape = ASCII_ESCAPE.matcher(text);
    return escape.find()
        && escape
            .replaceAll(
                found ->
                    Matcher.quoteReplacement(
                        Character.toString(Integer.parseInt(found.group(1), 16))))
            .toLowerCase(Locale.ROOT)
            .contains("service");
  }

  private Query parse(String text, List<Token> tokens) {
    Query query = new Query();
    prefixes.forEach(query::setPrefix);
    try {
      return QueryFactory.parse(query, text, BASE, Syntax.syntaxSPARQL_11);
    } catch (StackOverflowError e) {
      throw new InvalidQueryException(Reason.TOO_DEEP);
    } catch (QueryException e) {
      throw invalid(tokens, e);
    }
  }

  /** Finds out what is wrong. The message of Jena is not used, because it quotes the query. */
  private InvalidQueryException invalid(List<Token> tokens, QueryException failure) {
    if (failure.getCause() instanceof StackOverflowError) {
      return new InvalidQueryException(Reason.TOO_DEEP);
    }
    int line = failure instanceof QueryParseException parsing ? parsing.getLine() : 0;
    int column = failure instanceof QueryParseException parsing ? parsing.getColumn() : 0;
    if (isUpdate(tokens)) {
      return new InvalidQueryException(Reason.UPDATE);
    }
    Set<String> declared = Prefixes.in(tokens).declared();
    for (Token token : tokens) {
      if (token.beginLine == line
          && token.beginColumn == column
          && Prefixes.isName(token)
          && !declared.contains(Prefixes.of(token))
          && !prefixes.containsKey(Prefixes.of(token))) {
        return new InvalidQueryException(Reason.UNKNOWN_PREFIX, line, column);
      }
    }
    if (failure.getMessage() != null && failure.getMessage().startsWith("Encountered")) {
      // Jena gives the place of the last word that was right
      for (Token token : tokens) {
        if (token.beginLine > line || token.beginLine == line && token.beginColumn > column) {
          return new InvalidQueryException(Reason.SYNTAX, token.beginLine, token.beginColumn);
        }
      }
    }
    return new InvalidQueryException(Reason.SYNTAX, line, column);
  }

  /** Whether the first word after the declarations is one of an update. */
  private static boolean isUpdate(List<Token> tokens) {
    int next = 0;
    while (next < tokens.size()) {
      switch (tokens.get(next).kind) {
        case SPARQLParser11Constants.BASE -> next += 2;
        case SPARQLParser11Constants.PREFIX -> next += 3;
        default -> {
          return UPDATES.contains(tokens.get(next).kind);
        }
      }
    }
    return false;
  }

  private static List<Token> tokens(String text) {
    SPARQLParser11TokenManager source =
        new SPARQLParser11TokenManager(new JavaCharStream(new StringReader(text)));
    List<Token> tokens = new ArrayList<>();
    try {
      Token token = source.getNextToken();
      while (token.kind != SPARQLParser11Constants.EOF) {
        tokens.add(token);
        token = source.getNextToken();
      }
    } catch (TokenMgrError e) {
      Matcher place = LEXICAL_ERROR.matcher(String.valueOf(e.getMessage()));
      if (place.find()) {
        throw new InvalidQueryException(
            Reason.SYNTAX, Integer.parseInt(place.group(1)), Integer.parseInt(place.group(2)));
      }
      throw new InvalidQueryException(Reason.SYNTAX);
    }
    return tokens;
  }

  private static QueryForm form(Query query) {
    return switch (query.queryType()) {
      case SELECT -> QueryForm.SELECT;
      case ASK -> QueryForm.ASK;
      case CONSTRUCT -> QueryForm.CONSTRUCT;
      case DESCRIBE -> QueryForm.DESCRIBE;
      default -> throw new InvalidQueryException(Reason.SYNTAX);
    };
  }

  /**
   * Puts declarations before the word that gives a query its form. That is always after a {@code
   * BASE}, because some stores refuse one that is not at the start. The lines stay the same, so
   * that the data source counts them as the caller does.
   */
  private static String insert(String text, List<Token> tokens, CharSequence declarations) {
    Token form =
        tokens.stream().filter(token -> FORMS.contains(token.kind)).findFirst().orElseThrow();
    int place = offset(text, form.beginLine, form.beginColumn);
    return new StringBuilder(text).insert(place, declarations).toString();
  }

  /** The place of a line and a column in a text, both from 1, as the tokenizer counts them. */
  private static int offset(String text, int line, int column) {
    int start = 0;
    for (int passed = 1; passed < line; passed++) {
      while (text.charAt(start) != '\n' && text.charAt(start) != '\r') {
        start++;
      }
      start += text.startsWith("\r\n", start) ? 2 : 1;
    }
    return start + column - 1;
  }

  /**
   * The prefixes in a query.
   *
   * @param declared those that the query declares
   * @param used those of its names, in alphabetical order
   */
  private record Prefixes(Set<String> declared, Set<String> used) {

    static Prefixes in(List<Token> tokens) {
      Prefixes prefixes = new Prefixes(new TreeSet<>(), new TreeSet<>());
      boolean isDeclaration = false;
      for (Token token : tokens) {
        if (isName(token)) {
          (isDeclaration ? prefixes.declared : prefixes.used).add(of(token));
        }
        isDeclaration = token.kind == SPARQLParser11Constants.PREFIX;
      }
      return prefixes;
    }

    static boolean isName(Token token) {
      return token.kind == SPARQLParser11Constants.PNAME_NS
          || token.kind == SPARQLParser11Constants.PNAME_LN;
    }

    static String of(Token name) {
      return name.image.substring(0, name.image.indexOf(':'));
    }
  }
}
