package config;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Paths;
import java.util.Properties;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Centralized configuration manager that handles environment-specific configurations
 * with cross-platform file path support and logging configuration.
 * Supports both Docker and local deployments without code recompilation.
 */
public class ConfigurationManager {
    private static final String DEFAULT_CONFIG = "config.properties";
    private static final String ENV_CONFIG_PATH = "CONFIG_PATH";
    private static final String ENV_DEPLOYMENT = "DEPLOYMENT_ENV";  // "docker" or "local"

    private final Properties properties;
    private static ConfigurationManager instance;
    private Logger logger;

    private ConfigurationManager() {
        this.properties = loadConfiguration();
        configureLogging();
    }

    public static synchronized ConfigurationManager getInstance() {
        if (instance == null) {
            instance = new ConfigurationManager();
        }
        return instance;
    }

    /**
     * Load configuration with priority order:
     * 1. External config file (CONFIG_PATH env variable)
     * 2. Docker config (if DEPLOYMENT_ENV=docker)
     * 3. Local config file
     * 4. Default config from classpath
     * 5. Hardcoded defaults
     */
    private Properties loadConfiguration() {
        Properties props = new Properties();
        String configPath = System.getenv(ENV_CONFIG_PATH);
        String deployment = System.getenv(ENV_DEPLOYMENT);

        try {
            InputStream input = null;

            // Priority 1: External config file specified by environment variable
            if (configPath != null) {
                input = new FileInputStream(configPath);
                System.out.println("Loading configuration from: " + configPath);
            }
            // Priority 2: Docker-specific config if running in Docker
            else if ("docker".equalsIgnoreCase(deployment)) {
                input = getClass().getClassLoader().getResourceAsStream("config-docker.properties");
                System.out.println("Loading Docker configuration");
            }
            // Priority 3: Local config file in current directory
            else {
                try {
                    input = new FileInputStream("config-local.properties");
                    System.out.println("Loading local configuration from file");
                } catch (IOException e) {
                    // Fall back to classpath resource
                    input = getClass().getClassLoader().getResourceAsStream("config-local.properties");
                    if (input == null) {
                        // Final fallback to default config
                        input = getClass().getClassLoader().getResourceAsStream(DEFAULT_CONFIG);
                        System.out.println("Loading default configuration");
                    } else {
                        System.out.println("Loading local configuration from classpath");
                    }
                }
            }

            if (input != null) {
                props.load(input);
                input.close();
            } else {
                System.err.println("No configuration file found, using defaults");
                setDefaults(props);
            }

            // Override with system properties if set (for Docker environment variables)
            Properties sysProps = System.getProperties();
            sysProps.forEach((key, value) -> {
                String keyStr = key.toString();
                if (keyStr.startsWith("app.")) {
                    props.setProperty(keyStr.substring(4), value.toString());
                }
            });

        } catch (IOException e) {
            System.err.println("Error loading configuration: " + e.getMessage());
            setDefaults(props);
        }

        return props;
    }

    /**
     * Set default configuration values
     */
    private void setDefaults(Properties props) {
        // Master server defaults
        props.setProperty("master.host", "localhost");
        props.setProperty("master.port", "8080");

        // Worker defaults
        props.setProperty("worker.count", "3");
        props.setProperty("worker.host", "localhost");
        props.setProperty("worker.base.port", "8090");

        // Reducer defaults
        props.setProperty("reducer.count", "2");
        props.setProperty("reducer.host", "localhost");
        props.setProperty("reducer.base.port", "8095");

        // Connection defaults
        props.setProperty("connection.timeout", "15000");
        props.setProperty("connection.retry.max", "5");
        props.setProperty("connection.retry.delay", "5000");

        // Thread pool defaults
        props.setProperty("thread.pool.size", "15");

        // Replication defaults
        props.setProperty("replication.factor", "3");

        // Logging defaults (cross-platform)
        props.setProperty("logging.level", "INFO");
        props.setProperty("logging.dir", "logs");
        props.setProperty("logging.filename", "backend.log");

        // Other defaults
        props.setProperty("request.timeout", "10000");
        props.setProperty("max.connections", "100");
    }

    /**
     * Configure logging with cross-platform path handling
     */
    private void configureLogging() {
        try {
            // Get logging configuration
            String logLevel = properties.getProperty("logging.level", "INFO");
            String logDir = properties.getProperty("logging.dir", "logs");
            String logFilename = properties.getProperty("logging.filename", "backend.log");

            // Use cross-platform path construction
            File logFile = new File(logDir, logFilename);
            String logPath = logFile.getPath();

            // Create directory if it doesn't exist
            File parentDir = logFile.getParentFile();
            if (parentDir != null && !parentDir.exists()) {
                boolean created = parentDir.mkdirs();
                System.out.println("Created log directory: " + parentDir + " = " + created);
            }

            // Configure root logger
            Logger rootLogger = Logger.getLogger("");
            rootLogger.setLevel(Level.parse(logLevel));

            // Remove default console handlers to avoid duplicate output
            rootLogger.getHandlers()[0].setLevel(Level.OFF);

            // Add file handler
            FileHandler fileHandler = new FileHandler(logPath, true);
            fileHandler.setFormatter(new SimpleFormatter());
            rootLogger.addHandler(fileHandler);

            this.logger = Logger.getLogger(ConfigurationManager.class.getName());
            logger.info("Logging configured - Level: " + logLevel + ", File: " + logPath);

        } catch (Exception e) {
            System.err.println("Error configuring logging: " + e.getMessage());
            this.logger = Logger.getLogger(ConfigurationManager.class.getName());
        }
    }

    /**
     * Convert Unix-style path to platform-specific path
     */
    private String convertToPlatformPath(String unixPath) {
        return unixPath.replace("/", File.separator);
    }

    /**
     * Get cross-platform file path
     */
    public String getFilePath(String... pathComponents) {
        return Paths.get(String.join(File.separator, pathComponents)).toString();
    }

    /**
     * Get sample data directory path (cross-platform)
     */
    public String getSampleDataPath() {
        return getFilePath(System.getProperty("user.dir"), "sample-data", "stores");
    }

    // =========================
    // Configuration Getters
    // =========================

    public String getMasterHost() {
        return properties.getProperty("master.host", "localhost");
    }

    public int getMasterPort() {
        return getInt("master.port", 8080);
    }
    
    public int getWorkerCount() {
        return getInt("worker.count", 3);
    }

    public String getWorkerHost(int workerId) {
        return properties.getProperty("worker." + workerId + ".host", 
                properties.getProperty("worker.host", "localhost"));
    }

    public int getWorkerPort(int workerId) {
        String specificPort = properties.getProperty("worker." + workerId + ".port");
        if (specificPort != null) {
            return Integer.parseInt(specificPort);
        }
        return getInt("worker.base.port", 8090) + workerId;
    }

    public int getReducerCount() {
        return getInt("reducer.count", 2);
    }

    public String getReducerHost(int reducerId) {
        return properties.getProperty("reducer." + reducerId + ".host", 
                properties.getProperty("reducer.host", "localhost"));
    }

    public int getReducerPort(int reducerId) {
        String specificPort = properties.getProperty("reducer." + reducerId + ".port");
        if (specificPort != null) {
            return Integer.parseInt(specificPort);
        }
        return getInt("reducer.base.port", 8095) + reducerId;
    }

    public int getConnectionTimeout() {
        return getInt("connection.timeout", 15000);
    }

    public int getMaxRetries() {
        return getInt("connection.retry.max", 5);
    }

    public int getRetryDelay() {
        return getInt("connection.retry.delay", 5000);
    }

    public int getThreadPoolSize() {
        return getInt("thread.pool.size", 15);
    }

    public String getLogLevel() {
        return properties.getProperty("logging.level", "INFO");
    }

    public int getReplicationFactor() {
        return getInt("replication.factor", 3);
    }

    public int getRequestTimeout() {
        return getInt("request.timeout", 10000);
    }

    public int getMaxConnections() {
        return getInt("max.connections", 100);
    }

    // =========================
    // Helper Methods
    // =========================

    private int getInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(properties.getProperty(key, String.valueOf(defaultValue)));
        } catch (NumberFormatException e) {
            if (logger != null) {
                logger.warning("Invalid integer value for " + key + ", using default: " + defaultValue);
            } else {
                System.err.println("Invalid integer value for " + key + ", using default: " + defaultValue);
            }
            return defaultValue;
        }
    }

    public String getString(String key, String defaultValue) {
        return properties.getProperty(key, defaultValue);
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        return Boolean.parseBoolean(properties.getProperty(key, String.valueOf(defaultValue)));
    }

    public double getDouble(String key, double defaultValue) {
        try {
            return Double.parseDouble(properties.getProperty(key, String.valueOf(defaultValue)));
        } catch (NumberFormatException e) {
            if (logger != null) {
                logger.warning("Invalid double value for " + key + ", using default: " + defaultValue);
            }
            return defaultValue;
        }
    }

    /**
     * Get all properties (for debugging)
     */
    public Properties getAllProperties() {
        return (Properties) properties.clone();
    }

    /**
     * Check if running in Docker environment
     */
    public boolean isDockerEnvironment() {
        return "docker".equalsIgnoreCase(System.getenv(ENV_DEPLOYMENT));
    }

    /**
     * Print configuration summary
     */
    public void printConfiguration() {
        System.out.println("=== Configuration Summary ===");
        System.out.println("Environment: " + (isDockerEnvironment() ? "Docker" : "Local"));
        System.out.println("Master: " + getMasterHost() + ":" + getMasterPort());
        System.out.println("Workers: " + getWorkerCount());
        for (int i = 0; i < getWorkerCount(); i++) {
            System.out.println("  Worker " + i + ": " + getWorkerHost(i) + ":" + getWorkerPort(i));
        }
        System.out.println("Reducers: " + getReducerCount());
        for (int i = 0; i < getReducerCount(); i++) {
            System.out.println("  Reducer " + i + ": " + getReducerHost(i) + ":" + getReducerPort(i));
        }
        System.out.println("Replication Factor: " + getReplicationFactor());
        System.out.println("Thread Pool Size: " + getThreadPoolSize());
        System.out.println("Sample Data Path: " + getSampleDataPath());
        System.out.println("===============================");
    }

    // Debug main method
    public static void main(String[] args) {
        ConfigurationManager config = ConfigurationManager.getInstance();
        config.printConfiguration();

        // Test cross-platform paths
        System.out.println("\n=== Path Testing ===");
        System.out.println("Sample data path: " + config.getSampleDataPath());
        System.out.println("Cross-platform path: " + config.getFilePath("logs", "app.log"));
        System.out.println("Platform separator: '" + File.separator + "'");
    }
}
