package be.vlaanderen.omgeving.spiegel.adapter.in.rest.problem;

/** Ends a request with a problem. */
public final class ProblemException extends RuntimeException {

  private final ProblemType type;
  private boolean variesOnAccept;
  private boolean cacheable = true;
  private String challenge;

  public ProblemException(ProblemType type) {
    this(type, null);
  }

  /**
   * @param detail what the client can do about it, for the response; never from a data source
   */
  public ProblemException(ProblemType type, String detail) {
    super(detail, null, false, false);
    this.type = type;
  }

  /** Says that another {@code Accept} header could give another answer. */
  public ProblemException varyingOnAccept() {
    variesOnAccept = true;
    return this;
  }

  /**
   * Says that the same request can soon have another answer, so that no cache may keep this one.
   */
  public ProblemException notCacheable() {
    cacheable = false;
    return this;
  }

  /** Says how a client can prove who it is, in the {@code WWW-Authenticate} header. */
  public ProblemException challenging(String challenge) {
    this.challenge = challenge;
    return this;
  }

  public ProblemType type() {
    return type;
  }

  boolean variesOnAccept() {
    return variesOnAccept;
  }

  /** What {@link #challenging} set, or {@code null}. */
  String challenge() {
    return challenge;
  }

  boolean isCacheable() {
    return cacheable;
  }
}
