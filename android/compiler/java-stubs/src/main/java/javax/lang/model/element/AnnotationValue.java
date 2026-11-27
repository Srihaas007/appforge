package javax.lang.model.element;

/**
 * Stub implementation for Android compatibility.
 */
public interface AnnotationValue {
    Object getValue();
    String toString();
    <R, P> R accept(AnnotationValueVisitor<R, P> v, P p);
}
