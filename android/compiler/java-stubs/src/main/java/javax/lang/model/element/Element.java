package javax.lang.model.element;

import javax.lang.model.type.TypeMirror;
import javax.lang.model.AnnotatedConstruct;
import java.util.List;
import java.util.Set;

/**
 * Stub implementation for Android compatibility.
 */
public interface Element extends AnnotatedConstruct {
    TypeMirror asType();
    ElementKind getKind();
    Set<Modifier> getModifiers();
    Name getSimpleName();
    Element getEnclosingElement();
    List<? extends Element> getEnclosedElements();
    <A extends java.lang.annotation.Annotation> A getAnnotation(Class<A> annotationType);
    <A extends java.lang.annotation.Annotation> A[] getAnnotationsByType(Class<A> annotationType);
}
