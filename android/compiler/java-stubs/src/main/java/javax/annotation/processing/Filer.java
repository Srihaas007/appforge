package javax.annotation.processing;

import javax.lang.model.element.Element;
import javax.tools.FileObject;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import java.io.IOException;

/**
 * Stub implementation for Android compatibility.
 */
public interface Filer {
    JavaFileObject createSourceFile(CharSequence name, Element... originatingElements) throws IOException;
    JavaFileObject createClassFile(CharSequence name, Element... originatingElements) throws IOException;
    FileObject createResource(JavaFileManager.Location location, CharSequence pkg, CharSequence relativeName, Element... originatingElements) throws IOException;
    FileObject getResource(JavaFileManager.Location location, CharSequence pkg, CharSequence relativeName) throws IOException;
}
