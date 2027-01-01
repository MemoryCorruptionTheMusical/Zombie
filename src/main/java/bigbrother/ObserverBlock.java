package bigbrother;

import com.google.gson.JsonObject;
import java.util.function.Consumer;

/** Observer-side companion supplied by a trusted Block through Java ServiceLoader. */
public interface ObserverBlock extends AutoCloseable {
    void start(long hostPid, Consumer<JsonObject> emit);
    void accept(JsonObject event);
    @Override void close();
}
