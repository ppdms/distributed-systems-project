package master;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import config.ConfigManager;

/**
 * ReplicaManager handles replica placement, tracking, and failover for active replication.
 * Ensures data availability by maintaining multiple copies of each store's data across workers.
 */
public class ReplicaManager {
    private static final Logger logger = Logger.getLogger(ReplicaManager.class.getName());

    private final ConfigManager config;
    private final int replicationFactor;
    private final int workerCount;

    // Store name -> List of worker IDs that have replicas (first is primary)
    private final Map<String, List<Integer>> storeReplicas = new ConcurrentHashMap<>();

    // Worker ID -> Set of store names it hosts
    private final Map<Integer, Set<String>> workerStores = new ConcurrentHashMap<>();

    // Worker health status
    private final Map<Integer, Boolean> workerHealth = new ConcurrentHashMap<>();

    // Last health check timestamp for each worker
    private final Map<Integer, Long> lastHealthCheck = new ConcurrentHashMap<>();

    private static final long HEALTH_CHECK_TIMEOUT = 30000;  // 30 seconds

    public ReplicaManager() {
        this.config = ConfigManager.getInstance();
        this.replicationFactor = config.getReplicationFactor();
        this.workerCount = config.getWorkerCount();

        // Initialize worker health status
        for (int i = 0; i < workerCount; i++) {
            workerHealth.put(i, true);
            workerStores.put(i, ConcurrentHashMap.newKeySet());
            lastHealthCheck.put(i, System.currentTimeMillis());
        }

        logger.info("ReplicaManager initialized with replication factor: " + replicationFactor + 
                   ", worker count: " + workerCount);
    }

    /**
     * Get the primary worker for a store (first replica).
     */
    public Integer getPrimaryWorker(String storeName) {
        List<Integer> replicas = storeReplicas.get(storeName);
        if (replicas == null || replicas.isEmpty()) {
            return null;
        }

        // Find first healthy worker in replica list
        for (Integer workerId : replicas) {
            if (isWorkerHealthy(workerId)) {
                return workerId;
            }
        }

        return null;  // No healthy replicas
    }

    /**
     * Get all healthy replica workers for a store.
     */
    public List<Integer> getHealthyReplicas(String storeName) {
        List<Integer> replicas = storeReplicas.get(storeName);
        if (replicas == null) {
            return new ArrayList<>();
        }

        List<Integer> healthyReplicas = new ArrayList<>();
        for (Integer workerId : replicas) {
            if (isWorkerHealthy(workerId)) {
                healthyReplicas.add(workerId);
            }
        }

        return healthyReplicas;
    }

    /**
     * Get all replica workers for a store (including unhealthy ones).
     */
    public List<Integer> getAllReplicas(String storeName) {
        return new ArrayList<>(storeReplicas.getOrDefault(storeName, new ArrayList<>()));
    }

    /**
     * Add a new store and assign replicas.
     */
    public List<Integer> assignReplicas(String storeName) {
        if (storeReplicas.containsKey(storeName)) {
            List<Integer> existing = storeReplicas.get(storeName);
            logger.info("Store '" + storeName + "' already has replicas: " + existing);
            return existing;
        }

        List<Integer> healthyWorkers = getHealthyWorkers();
        logger.info("Healthy workers available for store '" + storeName + "': " + healthyWorkers + " (total: " + workerCount + ")");
        
        if (healthyWorkers.isEmpty()) {
            logger.severe("No healthy workers available for store '" + storeName + "' - cannot assign replicas!");
            return new ArrayList<>();
        }

        List<Integer> assignedReplicas = selectReplicaWorkers(storeName);
        storeReplicas.put(storeName, assignedReplicas);

        // Update worker-to-store mapping
        for (Integer workerId : assignedReplicas) {
            workerStores.get(workerId).add(storeName);
        }

        logger.info("Assigned replicas for store '" + storeName + "': " + assignedReplicas);
        return assignedReplicas;
    }

    /**
     * Remove a store and its replicas.
     */
    public void removeStore(String storeName) {
        List<Integer> replicas = storeReplicas.remove(storeName);
        if (replicas != null) {
            for (Integer workerId : replicas) {
                Set<String> stores = workerStores.get(workerId);
                if (stores != null) {
                    stores.remove(storeName);
                }
            }
            logger.info("Removed store '" + storeName + "' from replicas: " + replicas);
        }
    }

    /**
     * Select workers for replicas using consistent hashing with load balancing.
     */
    private List<Integer> selectReplicaWorkers(String storeName) {
        List<Integer> selectedWorkers = new ArrayList<>();
        List<Integer> availableWorkers = getHealthyWorkers();

        if (availableWorkers.size() < replicationFactor) {
            logger.warning("Not enough healthy workers for full replication. Available: " + 
                          availableWorkers.size() + ", Required: " + replicationFactor);
        }

        // Use consistent hashing to determine primary worker
        int primaryWorker = Math.abs(storeName.hashCode() % workerCount);

        // Ensure primary is healthy, otherwise find next healthy worker
        if (!isWorkerHealthy(primaryWorker)) {
            primaryWorker = findNextHealthyWorker(primaryWorker);
        }

        if (primaryWorker != -1) {
            selectedWorkers.add(primaryWorker);
        }

        // Select additional replicas, avoiding the primary and balancing load
        Set<Integer> used = new HashSet<>(selectedWorkers);
        List<Integer> candidates = new ArrayList<>(availableWorkers);
        candidates.removeAll(used);

        // Sort candidates by current load (number of stores they host)
        candidates.sort((w1, w2) -> Integer.compare(
            workerStores.get(w1).size(), 
            workerStores.get(w2).size()
        ));

        // Add replicas up to replication factor
        for (int i = 0; i < Math.min(replicationFactor - 1, candidates.size()); i++) {
            selectedWorkers.add(candidates.get(i));
        }

        return selectedWorkers;
    }

    /**
     * Find the next healthy worker starting from a given worker ID.
     */
    private int findNextHealthyWorker(int startWorker) {
        for (int i = 0; i < workerCount; i++) {
            int workerId = (startWorker + i) % workerCount;
            if (isWorkerHealthy(workerId)) {
                return workerId;
            }
        }
        return -1;  // No healthy workers
    }

    /**
     * Get list of healthy workers.
     */
    public List<Integer> getHealthyWorkers() {
        List<Integer> healthy = new ArrayList<>();
        for (int i = 0; i < workerCount; i++) {
            if (isWorkerHealthy(i)) {
                healthy.add(i);
            }
        }
        return healthy;
    }

    /**
     * Check if a worker is healthy.
     */
    public boolean isWorkerHealthy(int workerId) {
        if (workerId < 0 || workerId >= workerCount) {
            return false;
        }

        Boolean health = workerHealth.get(workerId);
        Long lastCheck = lastHealthCheck.get(workerId);

        if (health == null || lastCheck == null) {
            return false;
        }

        // Consider worker unhealthy if no recent health check
        long timeSinceLastCheck = System.currentTimeMillis() - lastCheck;
        if (timeSinceLastCheck > HEALTH_CHECK_TIMEOUT) {
            markWorkerUnhealthy(workerId);
            return false;
        }

        return health;
    }

    /**
     * Mark a worker as healthy.
     */
    public void markWorkerHealthy(int workerId) {
        boolean wasUnhealthy = !workerHealth.getOrDefault(workerId, true);
        workerHealth.put(workerId, true);
        lastHealthCheck.put(workerId, System.currentTimeMillis());

        if (wasUnhealthy) {
            logger.info("Worker " + workerId + " marked as healthy - back online");
            // Trigger replica rebalancing to potentially use this worker
            rebalanceReplicas();
        }
    }

    /**
     * Mark a worker as unhealthy.
     */
    public void markWorkerUnhealthy(int workerId) {
        boolean wasHealthy = workerHealth.getOrDefault(workerId, true);
        workerHealth.put(workerId, false);

        if (wasHealthy) {
            logger.warning("Worker " + workerId + " marked as unhealthy");
            // Trigger replica rebalancing
            rebalanceReplicas();
        }
    }

    /**
     * Rebalance replicas when worker health changes.
     */
    private void rebalanceReplicas() {
        logger.info("Starting replica rebalancing...");

        List<String> storesNeedingReplicas = new ArrayList<>();

        // Check each store's replica health
        for (Map.Entry<String, List<Integer>> entry : storeReplicas.entrySet()) {
            String storeName = entry.getKey();
            List<Integer> replicas = entry.getValue();

            long healthyReplicas = replicas.stream()
                .mapToLong(workerId -> isWorkerHealthy(workerId) ? 1 : 0)
                .sum();

            if (healthyReplicas < replicationFactor) {
                storesNeedingReplicas.add(storeName);
            }
        }

        // Reassign replicas for stores that need them
        for (String storeName : storesNeedingReplicas) {
            reassignReplicas(storeName);
        }

        logger.info("Replica rebalancing completed. Processed " + storesNeedingReplicas.size() + " stores");
    }

    /**
     * Reassign replicas for a store that has lost replicas.
     */
    private void reassignReplicas(String storeName) {
        List<Integer> currentReplicas = storeReplicas.get(storeName);
        if (currentReplicas == null) {
            return;
        }

        // Remove unhealthy workers from replica list
        List<Integer> healthyReplicas = new ArrayList<>();
        for (Integer workerId : currentReplicas) {
            if (isWorkerHealthy(workerId)) {
                healthyReplicas.add(workerId);
            } else {
                // Remove from worker-to-store mapping
                Set<String> stores = workerStores.get(workerId);
                if (stores != null) {
                    stores.remove(storeName);
                }
            }
        }

        // Add new replicas if needed
        List<Integer> availableWorkers = getHealthyWorkers();
        availableWorkers.removeAll(healthyReplicas);

        // Sort by load
        availableWorkers.sort((w1, w2) -> Integer.compare(
            workerStores.get(w1).size(), 
            workerStores.get(w2).size()
        ));

        int neededReplicas = replicationFactor - healthyReplicas.size();
        for (int i = 0; i < Math.min(neededReplicas, availableWorkers.size()); i++) {
            Integer newWorker = availableWorkers.get(i);
            healthyReplicas.add(newWorker);
            workerStores.get(newWorker).add(storeName);
        }

        storeReplicas.put(storeName, healthyReplicas);
        logger.info("Reassigned replicas for store '" + storeName + "': " + healthyReplicas);
    }

    /**
     * Get statistics about replica distribution.
     */
    public Map<String, Object> getReplicationStats() {
        Map<String, Object> stats = new HashMap<>();

        int totalStores = storeReplicas.size();
        int healthyWorkers = getHealthyWorkers().size();

        // Calculate average replicas per store
        double avgReplicas = storeReplicas.values().stream()
            .mapToInt(replicas -> (int) replicas.stream()
                .mapToLong(workerId -> isWorkerHealthy(workerId) ? 1 : 0)
                .sum())
            .average()
            .orElse(0.0);

        // Calculate load distribution
        Map<Integer, Integer> loadDistribution = new HashMap<>();
        for (int i = 0; i < workerCount; i++) {
            loadDistribution.put(i, workerStores.get(i).size());
        }

        stats.put("totalStores", totalStores);
        stats.put("healthyWorkers", healthyWorkers);
        stats.put("replicationFactor", replicationFactor);
        stats.put("averageReplicasPerStore", avgReplicas);
        stats.put("loadDistribution", loadDistribution);
        stats.put("workerHealth", new HashMap<>(workerHealth));

        return stats;
    }
}
