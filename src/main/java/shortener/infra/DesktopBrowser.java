package shortener.infra;

import shortener.core.Browser;
import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;

/** Opens URLs using the operating system's default browser. */
public final class DesktopBrowser implements Browser {
    @Override public void open(URI uri) throws IOException {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            throw new IOException("Открытие браузера недоступно в этой среде");
        }
        Desktop.getDesktop().browse(uri);
    }
}
