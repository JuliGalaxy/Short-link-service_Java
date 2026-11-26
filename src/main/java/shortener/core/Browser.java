package shortener.core;

import java.io.IOException;
import java.net.URI;

/** Opens an address using the host environment. */
public interface Browser {
    void open(URI uri) throws IOException;
}
