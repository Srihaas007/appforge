package javax.lang.model.element;

import javax.lang.model.type.TypeMirror;
import java.util.List;

/**
 * Stub implementation for Android compatibility.
 */
public interface TypeElement extends Element, Parameterizable, QualifiedNameable {
    NestingKind getNestingKind();
    Name getQualifiedName();
    TypeMirror getSuperclass();
    List<? extends TypeMirror> getInterfaces();
    List<? extends TypeParameterElement> getTypeParameters();
}
