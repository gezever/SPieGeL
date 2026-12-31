package be.vlaanderen.omgeving.spiegel.adapter.out.sparqlendpoint.repository;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/** An answer that ends with an error when it is longer than allowed. */
final class BoundedBody extends FilterInputStream {

  private long room;
  private boolean overflown;

  /**
   * @param room the highest number of bytes to read
   */
  BoundedBody(InputStream body, long room) {
    super(body);
    this.room = room;
  }

  @Override
  public int read() throws IOException {
    int read = super.read();
    if (read >= 0) {
      if (room == 0) {
        overflown = true;
        throw new IOException("The answer is too long");
      }
      room--;
    }
    return read;
  }

  @Override
  public int read(byte[] buffer, int offset, int length) throws IOException {
    if (room == 0) {
      // Finds out whether the answer ends here
      return read();
    }
    int read = super.read(buffer, offset, (int) Math.min(length, room));
    room -= Math.max(read, 0);
    return read;
  }

  @Override
  public boolean markSupported() {
    return false;
  }

  boolean isOverflown() {
    return overflown;
  }
}
