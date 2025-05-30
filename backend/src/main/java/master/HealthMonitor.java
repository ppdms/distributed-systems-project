package master;

import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import config.ConfigManager;

/**
 * HealthMonitor periodically checks worker health and updates the ReplicaManager.
 * Performs simple TCP connection tests to determine if workers are responsive.
 */
public class HealthMonitor {
    private static final Logger logger = Logger.getLogger(HealthMonitor.class.getName());

    private final ConfigManager config;
    private final ReplicaManager replicaManager;
    private final ScheduledExecutorService scheduler;

    private static final int HEALTH_CHECK_INTERVAL = 10;  // 10 seconds
    private static final int CONNECTION_TIMEOUT = 5000;  // 5 seconds

    public HealthMonitor(ReplicaManager replicaManager) {
        this.config = ConfigManager.getInstance();
        this.replicaManager = replicaManager;
        this.scheduler = Executors.newScheduledThreadPool(2);
    }

    /**
     * Start periodic health monitoring.
     */
    public void start() {
        logger.info("Starting health monitor with " + HEALTH_CHECK_INTERVAL + "s interval");
        
        scheduler.scheduleAtFixedRate(
            this::performHealthChecks,
            0,  // Initial delay
            HEALTH_CHECK_INTERVAL,
            TimeUnit.SECONDS
        );
    }

    /**
     * Stop health monitoring.
     */
    public void stop() {
        logger.info("Stopping health monitor");
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Perform health checks on all workers.
     */
    private void performHealthChecks() {
        int workerCount = config.getWorkerCount();

        for (int workerId = 0; workerId < workerCount; workerId++) {
            checkWorkerHealth(workerId);
        }
    }

    /**
     * Check health of a specific worker.
     */
    private void checkWorkerHealth(int workerId) {
        String host = config.getWorkerHost(workerId);
        int port = config.getWorkerPort(workerId);

        logger.info("Checking health of worker " + workerId + " at " + host + ":" + port);

        boolean isHealthy = isWorkerReachable(host, port);

        if (isHealthy) {
            logger.info("Worker " + workerId + " is healthy");
            replicaManager.markWorkerHealthy(workerId);
        } else {
            logger.warning("Worker " + workerId + " (" + host + ":" + port + ") is unreachable");
            replicaManager.markWorkerUnhealthy(workerId);
        }
    }

    /**
     * Test if a worker is reachable by attempting a TCP connection.
     */
    private boolean isWorkerReachable(String host, int port) {
        try (Socket socket = new Socket()) {
            logger.fine("Attempting connection to " + host + ":" + port + " with timeout " + CONNECTION_TIMEOUT + "ms");
            socket.connect(new java.net.InetSocketAddress(host, port), CONNECTION_TIMEOUT);
            logger.fine("Successfully connected to " + host + ":" + port);
            return true;
        } catch (IOException e) {
            logger.warning("Failed to connect to " + host + ":" + port + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * Manually trigger a health check for all workers.
     */
    public void triggerHealthCheck() {
        logger.info("Manual health check triggered");
        scheduler.execute(this::performHealthChecks);
    }

    /**
     * Check if health monitoring is running.
     */
    public boolean isRunning() {
        return !scheduler.isShutdown();
    }
}
