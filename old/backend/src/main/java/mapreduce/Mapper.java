package mapreduce;

import java.io.Serializable;
import java.util.List;

/**
 * Interface for map operations in the MapReduce framework.
 * Maps input key/value pairs to a set of intermediate key/value pairs.
 */
public interface Mapper extends Serializable {
    /**
     * Maps input key/value pairs to intermediate key/value pairs.
     * 
     * @param key Input key
     * @param values List of values associated with the key
     * @param context Context for collecting mapped key/value pairs
     */
    void map(String key, List<String> values, MapContext context);
}
