package be.vlaanderen.omgeving.spiegel.adapter.in.rest.controller;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.accept.ContentNegotiationStrategy;
import org.springframework.web.context.request.NativeWebRequest;

/**
 * Lists the formats that a client accepts, the best first: the one of {@code _format}, or else
 * those of {@code Accept}. The client's quality counts first, and SPieGeL's own preference decides
 * between equals (FR-CN-08). Spring's own strategies keep the client's order instead.
 */
final class FormatNegotiation<F extends NegotiableFormat> implements ContentNegotiationStrategy {

  static final String PARAMETER = "_format";

  /** A type before a range of types. Parameters such as {@code profile} do not count. */
  private static final Comparator<MediaType> LEAST_SPECIFIC_FIRST =
      Comparator.<MediaType>comparingInt(
              range -> range.isWildcardType() ? 0 : range.isWildcardSubtype() ? 1 : 2)
          .thenComparingDouble(MediaType::getQualityValue);

  private final List<F> formats;
  private final Set<F> onlyByName;

  /**
   * @param formats the formats that there are, in the order of preference
   */
  FormatNegotiation(List<F> formats) {
    this(formats, Set.of());
  }

  /**
   * @param formats the formats that there are, in the order of preference
   * @param onlyByName those that a client only accepts if it writes their media type, and not with
   *     a range such as {@code *}{@code /*}
   */
  FormatNegotiation(List<F> formats, Set<F> onlyByName) {
    this.formats = formats;
    this.onlyByName = onlyByName;
  }

  /**
   * @return the media types of {@link #choose(NativeWebRequest)}
   */
  @Override
  public List<MediaType> resolveMediaTypes(NativeWebRequest request) {
    return choose(request).stream().map(NegotiableFormat::mediaType).toList();
  }

  /**
   * The formats that a client accepts, the best first.
   *
   * @return at least one format
   * @throws ProblemException if the client accepts none of the formats, or if its request cannot be
   *     read
   */
  List<F> choose(NativeWebRequest request) {
    String parameter = parameter(request);
    if (parameter != null) {
      return formats.stream()
          .filter(format -> format.extension().equals(parameter))
          .findFirst()
          .map(List::of)
          .orElseThrow(
              () ->
                  new ProblemException(
                      ProblemType.NOT_ACCEPTABLE,
                      "The value of _format is not one of " + extensions() + "."));
    }
    String[] headers = request.getHeaderValues(HttpHeaders.ACCEPT);
    return accepted(headers == null ? List.of() : List.of(headers));
  }

  /**
   * The formats that a client accepts, the best first.
   *
   * @param headers its {@code Accept} headers; without one, it accepts everything
   * @throws ProblemException if it accepts none, or if the headers cannot be read
   */
  List<F> accepted(List<String> headers) {
    List<MediaType> ranges = parse(headers);
    Map<F, Double> qualities = new LinkedHashMap<>();
    for (F format : formats) {
      double quality = quality(format, ranges);
      if (quality > 0) {
        qualities.put(format, quality);
      }
    }
    if (qualities.isEmpty()) {
      throw new ProblemException(
              ProblemType.NOT_ACCEPTABLE, "None of the media types in Accept is available.")
          .varyingOnAccept();
    }
    // The map has SPieGeL's order, and sorting keeps that between equals.
    return qualities.entrySet().stream()
        .sorted(Map.Entry.<F, Double>comparingByValue().reversed())
        .map(Map.Entry::getKey)
        .toList();
  }

  /**
   * How much a client wants a format, or zero if it does not accept it. Another name of the format
   * only counts if the client writes that name, and not for a range such as {@code *}{@code /*}.
   * And whoever excludes the type of the response does not get it by another name.
   */
  private double quality(F format, List<MediaType> ranges) {
    Optional<MediaType> own =
        best(format.mediaType(), ranges)
            .filter(range -> range.isConcrete() || !onlyByName.contains(format));
    double quality = own.map(MediaType::getQualityValue).orElse(0.0);
    if (quality == 0 && own.filter(MediaType::isConcrete).isPresent()) {
      return 0;
    }
    for (MediaType name : format.acceptedAs()) {
      quality =
          Math.max(
              quality,
              best(name, ranges)
                  .filter(MediaType::isConcrete)
                  .map(MediaType::getQualityValue)
                  .orElse(0.0));
    }
    return quality;
  }

  /** The most specific range with a media type. */
  private static Optional<MediaType> best(MediaType mediaType, List<MediaType> ranges) {
    return ranges.stream().filter(range -> range.includes(mediaType)).max(LEAST_SPECIFIC_FIRST);
  }

  private String extensions() {
    List<String> extensions = formats.stream().map(NegotiableFormat::extension).toList();
    return String.join(", ", extensions.subList(0, extensions.size() - 1))
        + " and "
        + extensions.getLast();
  }

  /** The value of {@code _format}, or {@code null} if a request has none. */
  static String parameter(NativeWebRequest request) {
    try {
      return request.getParameter(PARAMETER);
    } catch (IllegalStateException e) {
      // Tomcat cannot read the query string.
      throw new ProblemException(ProblemType.INVALID_REQUEST, "The query string cannot be parsed.");
    }
  }

  private static List<MediaType> parse(List<String> headers) {
    try {
      List<MediaType> ranges = MediaType.parseMediaTypes(headers);
      return ranges.isEmpty() ? List.of(MediaType.ALL) : ranges;
    } catch (IllegalArgumentException e) {
      throw new ProblemException(
          ProblemType.INVALID_REQUEST, "The Accept header cannot be parsed.");
    }
  }
}
