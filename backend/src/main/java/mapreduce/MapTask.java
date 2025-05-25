package mapreduce;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * A serializable task for map operations.
 * Used for sending map tasks to workers.
 */
public class MapTask implements Serializable {
    private static final long serialVersionUID = 1L;

    private String taskId;
    private Map<String, List<String>> inputData;
    private Mapper mapper;

    public MapTask(String taskId, Map<String, List<String>> inputData, Mapper mapper) {
        this.taskId = taskId;
        this.inputData = inputData;
        this.mapper = mapper;
    }

    public String getTaskId() {
        return taskId;
    }

    public Map<String, List<String>> getInputData() {
        return inputData;
    }

    public Mapper getMapper() {
        return mapper;
    }

    /**
     * Executes the map task and returns the intermediate results.
     */
    public Map<String, List<String>> execute() {
        MapContext context = new MapContext();

        for (Map.Entry<String, List<String>> entry : inputData.entrySet()) {
            mapper.map(entry.getKey(), entry.getValue(), context);
        }

        return context.getIntermediateData();
    }
}
