package mapreduce;

import java.io.Serializable;
import java.util.*;

/**
 * Context for reducers to emit output key/value pairs.
 */
public class ReduceContext implements Serializable {
    private Map<String, List<String>> outputData = new HashMap<>();
    
    /**
     * Writes a key/value pair to the output.
     */
    public void write(String key, String value) {
        if (!outputData.containsKey(key)) {
            outputData.put(key, new ArrayList<>());
        }
        outputData.get(key).add(value);
    }
    
    /**
     * Gets all output key/value pairs.
     */
    public Map<String, List<String>> getOutputData() {
        return outputData;
    }
}
