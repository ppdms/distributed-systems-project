package mapreduce;

import java.io.Serializable;
import java.util.List;

/**
 * Interface for reduce operations in the MapReduce framework.
 * Reduces a set of intermediate values which share a key to a smaller set of values.
 */
public interface Reducer extends Serializable {
    /**
     * Reduces values for a given key and collects the results.
     * 
     * @param key The key to reduce
     * @param values List of values to reduce
     * @param context Context for collecting reduced values
     */
    void reduce(String key, List<String> values, ReduceContext context);
}
