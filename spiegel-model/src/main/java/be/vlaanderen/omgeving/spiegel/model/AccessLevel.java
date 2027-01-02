package be.vlaanderen.omgeving.spiegel.model;

import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;

/**
 * The sensitivity level of data, and the clearance of a caller.
 *
 * <p>Levels are ordered from least to most sensitive. A caller cleared for a level may also see
 * every lower level (requirement FR-AC-02).
 *
 * <p>The core derives the level of a caller from their roles, because the level is part of the key
 * of everything that it stores. An outbound adapter only gets the level, and chooses the account or
 * the address that belongs to it. What that account may read is for the data source to decide (ADR
 * 0011).
 */
public enum AccessLevel {
  PUBLIC,
  INTERNAL,
  CONFIDENTIAL,
  SECRET,
  TOP_SECRET;

  private final String id = name().toLowerCase(Locale.ROOT).replace('_', '-');

  /** The name of this level in the configuration and the log, such as {@code top-secret}. */
  public String id() {
    return id;
  }

  /** Finds a level by its {@link #id()}, which has to be written exactly like that. */
  public static Optional<AccessLevel> find(String id) {
    return Arrays.stream(values()).filter(level -> level.id.equals(id)).findFirst();
  }

  /**
   * Returns the highest level among the given levels, or {@link #PUBLIC} when there are none.
   *
   * @param levels the levels granted to a caller, for example by their roles
   * @return the caller's effective level
   */
  public static AccessLevel highestOf(Collection<AccessLevel> levels) {
    return levels.stream().max(Comparator.naturalOrder()).orElse(PUBLIC);
  }

  /**
   * Tells whether a caller at this level may see data classified at the given level.
   *
   * @param required the level at which the data is classified
   * @return {@code true} if this level is at least as high as {@code required}
   */
  public boolean permits(AccessLevel required) {
    return compareTo(required) >= 0;
  }
}
