package mapreduce;

import java.util.List;
import java.util.Map;

public class ReduceTask {

    public Map<String, Integer> reduce(Map<String, List<Integer>> intermediateResults) {
        Map<String, Integer> finalResults = new HashMap<>();

        for (Map.Entry<String, List<Integer>> entry : intermediateResults.entrySet()) {
            String key = entry.getKey();
            List<Integer> values = entry.getValue();
            int sum = 0;

            for (Integer value : values) {
                sum += value;
            }

            finalResults.put(key, sum);
        }

        return finalResults;
    }
}
