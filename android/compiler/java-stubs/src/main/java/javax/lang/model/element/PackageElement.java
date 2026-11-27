package javax.lang.model.element;

/**
 * Stub implementation for Android compatibility.
 */
public interface PackageElement extends Element, QualifiedNameable {
    Name getQualifiedName();
    Name getSimpleName();
    boolean isUnnamed();
}
