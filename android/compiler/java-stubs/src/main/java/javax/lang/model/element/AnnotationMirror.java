package javax.lang.model.element;

import javax.lang.model.type.DeclaredType;
import java.util.Map;

/**
 * Stub implementation for Android compatibility.
 */
public interface AnnotationMirror {
    DeclaredType getAnnotationType();
    Map<? extends ExecutableElement, ? extends AnnotationValue> getElementValues();
}
