package javax.tools;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.Set;

/**
 * Stub implementation for Android compatibility.
 */
public interface Tool {
    int run(InputStream in, OutputStream out, OutputStream err, String... arguments);
    Set<SourceVersion> getSourceVersions();
}
