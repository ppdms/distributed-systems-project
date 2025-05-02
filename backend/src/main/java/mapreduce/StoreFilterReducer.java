package mapreduce;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class StoreFilterReducer implements Reducer {
    private static final long serialVersionUID = 1L;

    @Override
    public void reduce(String key, List<String> values, ReduceContext context) {
        // Use a Set to deduplicate the store JSON strings
        Set<String> uniqueStores = new HashSet<>();
        for (String storeData : values) {
            // Add returns true if the element was not already present
            if (uniqueStores.add(storeData)) {
                // Use the specific key expected by the MasterServer
                context.write("filtered_stores", storeData);
            }
        }
    }
}
