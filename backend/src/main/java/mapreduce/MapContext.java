package mapreduce;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Context for mappers to emit intermediate key/value pairs.
 */
public class MapContext implements Serializable {
    private Map<String, List<String>> intermediateData = new HashMap<>();
    
    /**
     * Writes a key/value pair to the intermediate data.
     */
    public void write(String key, String value) {
        if (!intermediateData.containsKey(key)) {
            intermediateData.put(key, new ArrayList<>());
        }
        intermediateData.get(key).add(value);
    }
    
    /**
     * Gets all intermediate key/value pairs.
     */
    public Map<String, List<String>> getIntermediateData() {
        return intermediateData;
    }
}
