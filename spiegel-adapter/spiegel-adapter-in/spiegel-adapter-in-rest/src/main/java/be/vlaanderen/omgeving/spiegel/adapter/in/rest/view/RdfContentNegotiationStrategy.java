package be.vlaanderen.omgeving.spiegel.adapter.in.rest.view;

import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemException;
import be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem.ProblemType;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToDoubleFunction;
import org.springframework.http.HttpHeaders;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.web.accept.ContentNegotiationStrategy;
import org.springframework.web.context.request.NativeWebRequest;

/**
 * Lists the RDF formats that a client accepts, the best one first, from {@code _format} or else
 * from {@code Accept}.
 *
 * <p>Spring's own strategies keep the client's order at equal quality, and do not exclude a format
 * with {@code q=0} under a wider range. Here SPieGeL's order decides, and the most specific range
 * determines the quality of a format (RFC 9110, section 12.5.1).
 */
public class RdfContentNegotiationStrategy implements ContentNegotiationStrategy {

  /** The query parameter that asks for a format. */
  public static final String FORMAT_PARAMETER = "_format";

  /**
   * Returns the acceptable formats, never an empty list.
   *
   * @throws ProblemException if no format is acceptable, or the request cannot be read
   */
  @Override
  public List<MediaType> resolveMediaTypes(NativeWebRequest request) {
    List<String> asked = formatParameter(request);
    return asked.isEmpty() ? fromAccept(request) : fromParameter(asked);
  }

  /** Returns the different values of {@code _format}, or an empty list if there are none. */
  public List<String> formatParameter(NativeWebRequest request) {
    String[] values;
    try {
      values = request.getParameterValues(FORMAT_PARAMETER);
    } catch (IllegalStateException e) { // how Tomcat reports a query string that is not valid
      throw new ProblemException(ProblemType.INVALID_REQUEST, "The query string cannot be parsed.");
    }
    return values == null ? List.of() : Arrays.stream(values).distinct().toList();
  }

  private static List<MediaType> fromParameter(List<String> asked) {
    if (asked.size() > 1) {
      throw new ProblemException(
          ProblemType.INVALID_REQUEST, "The request asks for more than one format.");
    }
    return RdfFormat.ofExtension(asked.getFirst())
        .map(format -> List.of(format.mediaType()))
        .orElseThrow(
            () ->
                new ProblemException(
                    ProblemType.NOT_ACCEPTABLE,
                    "The value of _format is not one of ttl, jsonld, nt, rdf and rj."));
  }

  private static List<MediaType> fromAccept(NativeWebRequest request) {
    List<MediaType> ranges = acceptedRanges(request);
    ToDoubleFunction<RdfFormat> quality = format -> quality(format.mediaType(), ranges);
    List<MediaType> acceptable =
        Arrays.stream(RdfFormat.values())
            .filter(format -> quality.applyAsDouble(format) > 0)
            // The sort is stable, so SPieGeL's order decides at equal quality.
            .sorted(Comparator.comparingDouble(quality).reversed())
            .map(RdfFormat::mediaType)
            .toList();
    if (acceptable.isEmpty()) {
      throw ProblemException.notAcceptableByHeader(
          "None of the media types in Accept is available.");
    }
    return acceptable;
  }

  private static List<MediaType> acceptedRanges(NativeWebRequest request) {
    String[] headers = request.getHeaderValues(HttpHeaders.ACCEPT);
    List<MediaType> ranges;
    try {
      ranges = headers == null ? List.of() : MediaType.parseMediaTypes(List.of(headers));
    } catch (InvalidMediaTypeException e) {
      throw new ProblemException(
          ProblemType.INVALID_REQUEST, "The Accept header cannot be parsed.");
    }
    return ranges.isEmpty() ? MEDIA_TYPE_ALL_LIST : ranges;
  }

  /** The quality that the most specific matching range gives a media type; 0 if none matches. */
  private static double quality(MediaType mediaType, List<MediaType> ranges) {
    int specificity = -1;
    double quality = 0;
    for (MediaType range : ranges) {
      if (range.includes(mediaType)) {
        int rangeSpecificity = specificity(range);
        if (rangeSpecificity > specificity) {
          specificity = rangeSpecificity;
          quality = range.getQualityValue();
        } else if (rangeSpecificity == specificity) {
          quality = Math.max(quality, range.getQualityValue());
        }
      }
    }
    return quality;
  }

  private static int specificity(MediaType range) {
    if (range.isWildcardType()) {
      return 0;
    }
    if (!range.isWildcardSubtype()) {
      return 3;
    }
    return range.getSubtype().equals("*") ? 1 : 2; // application/* or application/*+json
  }
}
