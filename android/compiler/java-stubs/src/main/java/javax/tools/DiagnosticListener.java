package javax.tools;

/**
 * Stub implementation for Android compatibility.
 */
public interface DiagnosticListener<S> {
    void report(Diagnostic<? extends S> diagnostic);
}
