package javax.lang.model.type;

import javax.lang.model.AnnotatedConstruct;

/**
 * Stub implementation for Android compatibility.
 */
public interface TypeMirror extends AnnotatedConstruct {
    TypeKind getKind();
    <R, P> R accept(TypeVisitor<R, P> v, P p);
}
