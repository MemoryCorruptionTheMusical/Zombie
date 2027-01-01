package bigbrother;

/** Optional host-side observer companion loaded only from explicitly configured packages. */
public interface HostBlock {
    void start(Policy policy) throws Exception;

    default void scriptScope(String runtime, String instance, String run, boolean entering) {}
    default void loaderSample(String runtime, String instance, Class<?> sample) {}
}
