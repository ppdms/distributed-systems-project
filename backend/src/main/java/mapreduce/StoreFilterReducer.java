package mapreduce;

import java.util.List;

public class StoreFilterReducer implements Reducer {
    private static final long serialVersionUID = 1L;

    @Override
    public void reduce(String key, List<String> values, ReduceContext context) {
        // Assuming the reducer is used to aggregate or filter the results
        // Here we simply write the filtered stores to the context
        for (String storeData : values) {
            context.write("filtered_stores", storeData);
        }
    }
}
