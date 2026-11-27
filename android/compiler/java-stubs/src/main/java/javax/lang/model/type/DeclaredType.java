package javax.lang.model.type;

import javax.lang.model.element.Element;
import java.util.List;

/**
 * Stub implementation for Android compatibility.
 */
public interface DeclaredType extends ReferenceType {
    Element asElement();
    TypeMirror getEnclosingType();
    List<? extends TypeMirror> getTypeArguments();
}
