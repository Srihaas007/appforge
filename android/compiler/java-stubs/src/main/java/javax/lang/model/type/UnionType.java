package javax.lang.model.type;

import java.util.List;

/**
 * Stub implementation for Android compatibility.
 */
public interface UnionType extends TypeMirror {
    List<? extends TypeMirror> getAlternatives();
}
