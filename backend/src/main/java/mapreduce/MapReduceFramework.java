package mapreduce;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * The MapReduce framework orchestrates the entire MapReduce process.
 * It handles task partitioning, coordination, and execution.
 */
public class MapReduceFramework implements Serializable {
    private final int numReducers;
    private final ExecutorService executorService;

    /**
     * Creates a new MapReduce framework with specified number of reducers.
     */
    public MapReduceFramework(int numReducers) {
        this.numReducers = numReducers;
        this.executorService = Executors.newFixedThreadPool(
            Math.max(Runtime.getRuntime().availableProcessors(), numReducers));
    }

    /**
     * Executes a complete MapReduce job.
     * 
     * @param inputData The input data to process
     * @param mapper The mapper implementation to use
     * @param reducer The reducer implementation to use
     * @return The final results of the MapReduce job
     */
    public Map<String, List<String>> execute(
            Map<String, List<String>> inputData,
            Mapper mapper,
            Reducer reducer) throws Exception {

        // STEP 1: MAP PHASE - Process the input data using the mapper
        List<MapContext> mapResults = executeMapPhase(inputData, mapper);

        // STEP 2: SHUFFLE PHASE - Organize intermediate data by keys
        Map<String, List<String>> shuffledData = shuffleMapResults(mapResults);

        // STEP 3: REDUCE PHASE - Process intermediate data using the reducer
        Map<String, List<String>> reduceResults = executeReducePhase(shuffledData, reducer);

        // Clean up resources
        executorService.shutdown();

        return reduceResults;
    }

    /**
     * Executes the Map phase by distributing input to mappers.
     */
    private List<MapContext> executeMapPhase(Map<String, List<String>> inputData, Mapper mapper) 
            throws InterruptedException, ExecutionException {

        List<Future<MapContext>> mapFutures = new ArrayList<>();

        // Divide the input data for parallel processing
        for (Map.Entry<String, List<String>> entry : inputData.entrySet()) {
            final String key = entry.getKey();
            final List<String> values = entry.getValue();

            // Submit each mapping task to the thread pool
            mapFutures.add(executorService.submit(() -> {
                MapContext context = new MapContext();
                mapper.map(key, values, context);
                return context;
            }));
        }

        // Collect the results from all map tasks
        List<MapContext> mapResults = new ArrayList<>();
        for (Future<MapContext> future : mapFutures) {
            mapResults.add(future.get());
        }

        return mapResults;
    }

    /**
     * Shuffles and sorts the map outputs by key.
     */
    private Map<String, List<String>> shuffleMapResults(List<MapContext> mapResults) {
        Map<String, List<String>> shuffledData = new HashMap<>();

        // Combine all intermediate data from map tasks
        for (MapContext context : mapResults) {
            Map<String, List<String>> intermediateData = context.getIntermediateData();

            // Merge intermediate data by key
            for (Map.Entry<String, List<String>> entry : intermediateData.entrySet()) {
                String key = entry.getKey();
                List<String> values = entry.getValue();

                if (!shuffledData.containsKey(key)) {
                    shuffledData.put(key, new ArrayList<>());
                }

                shuffledData.get(key).addAll(values);
            }
        }

        return shuffledData;
    }

    /**
     * Executes the Reduce phase by distributing keys to reducers.
     */
    private Map<String, List<String>> executeReducePhase(Map<String, List<String>> shuffledData, Reducer reducer) 
            throws InterruptedException, ExecutionException {

        // Split keys among reducers
        List<Set<String>> keyPartitions = partitionKeys(shuffledData.keySet());
        List<Future<ReduceContext>> reduceFutures = new ArrayList<>();

        // Submit reduce tasks
        for (Set<String> keySet : keyPartitions) {
            reduceFutures.add(executorService.submit(() -> {
                ReduceContext context = new ReduceContext();

                for (String key : keySet) {
                    List<String> values = shuffledData.get(key);
                    reducer.reduce(key, values, context);
                }

                return context;
            }));
        }

        // Collect and combine reduce results
        Map<String, List<String>> finalResults = new HashMap<>();
        for (Future<ReduceContext> future : reduceFutures) {
            ReduceContext context = future.get();
            finalResults.putAll(context.getOutputData());
        }

        return finalResults;
    }

    /**
     * Partitions keys evenly among reducers.
     */
    private List<Set<String>> partitionKeys(Set<String> keys) {
        List<Set<String>> partitions = new ArrayList<>();
        for (int i = 0; i < numReducers; i++) {
            partitions.add(new HashSet<>());
        }

        int partitionIndex = 0;
        for (String key : keys) {
            partitions.get(partitionIndex).add(key);
            partitionIndex = (partitionIndex + 1) % numReducers;
        }

        return partitions;
    }
}
