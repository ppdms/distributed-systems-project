package mapreduce;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * A serializable task for reduce operations.
 * Used for sending reduce tasks to workers.
 */
public class ReduceTask implements Serializable {
    private static final long serialVersionUID = 1L;

    private String taskId;
    private Map<String, List<String>> intermediateData;
    private Reducer reducer;

    public ReduceTask(String taskId, Map<String, List<String>> intermediateData, Reducer reducer) {
        this.taskId = taskId;
        this.intermediateData = intermediateData;
        this.reducer = reducer;
    }

    public String getTaskId() {
        return taskId;
    }

    public Map<String, List<String>> getIntermediateData() {
        return intermediateData;
    }

    public Reducer getReducer() {
        return reducer;
    }

    /**
     * Executes the reduce task and returns the results.
     */
    public Map<String, List<String>> execute() {
        ReduceContext context = new ReduceContext();

        for (Map.Entry<String, List<String>> entry : intermediateData.entrySet()) {
            reducer.reduce(entry.getKey(), entry.getValue(), context);
        }

        return context.getOutputData();
    }
}
