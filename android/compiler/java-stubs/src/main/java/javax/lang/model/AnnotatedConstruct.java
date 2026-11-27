package javax.lang.model;

import javax.lang.model.element.AnnotationMirror;
import java.lang.annotation.Annotation;
import java.util.List;

/**
 * Stub implementation for Android compatibility.
 */
public interface AnnotatedConstruct {
    List<? extends AnnotationMirror> getAnnotationMirrors();
    <A extends Annotation> A getAnnotation(Class<A> annotationType);
    <A extends Annotation> A[] getAnnotationsByType(Class<A> annotationType);
}
