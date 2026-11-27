package javax.tools;

import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;

/**
 * Stub implementation for Android compatibility.
 */
public interface JavaFileObject extends FileObject {
    enum Kind {
        SOURCE(".java"),
        CLASS(".class"),
        HTML(".html"),
        OTHER("");
        
        public final String extension;
        Kind(String extension) {
            this.extension = extension;
        }
    }
    
    Kind getKind();
    boolean isNameCompatible(String simpleName, Kind kind);
    NestingKind getNestingKind();
    Modifier getAccessLevel();
}
