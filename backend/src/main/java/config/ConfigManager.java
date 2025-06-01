package config;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Centralized configuration manager that handles environment-specific configurations.
 * Supports both Docker and local deployments without code recompilation.
 */
public class ConfigManager {
    private static final String DEFAULT_CONFIG = "config.properties";
    private static final String ENV_CONFIG_PATH = "CONFIG_PATH";
    private static final String ENV_DEPLOYMENT = "DEPLOYMENT_ENV";  // "docker" or "local"

    private final Properties properties;
    private static ConfigManager instance;

    private ConfigManager() {
        this.properties = loadConfiguration();
    }

    public static synchronized ConfigManager getInstance() {
        if (instance == null) {
            instance = new ConfigManager();
        }
        return instance;
    }

    private Properties loadConfiguration() {
        Properties props = new Properties();
        String configPath = System.getenv(ENV_CONFIG_PATH);
        String deployment = System.getenv(ENV_DEPLOYMENT);
    
        try {
            InputStream input = null;
            String configSource = null;

            // Priority 1: External config file specified by environment variable
            if (configPath != null) {
                input = new FileInputStream(configPath);
                configSource = "External config file: " + configPath;
            }
            // Priority 2: Docker-specific config if running in Docker
            else if ("docker".equalsIgnoreCase(deployment)) {
                input = getClass().getClassLoader().getResourceAsStream("config-docker.properties");
                configSource = "Docker configuration (classpath): config-docker.properties";
            }
            // Priority 3: Local config file in current directory
            else {
                // First try external file
                try {
                    input = new FileInputStream("config-local.properties");
                    configSource = "Local config file (filesystem): " + System.getProperty("user.dir") + "/config-local.properties";
                } catch (IOException e) {
                    // Fall back to classpath resource
                    input = getClass().getClassLoader().getResourceAsStream("config-local.properties");
                    if (input == null) {
                        // Final fallback to default config
                        input = getClass().getClassLoader().getResourceAsStream(DEFAULT_CONFIG);
                        configSource = "Default configuration (classpath): " + DEFAULT_CONFIG;
                    } else {
                        configSource = "Local configuration (classpath): config-local.properties";
                    }
                }
            }

            System.out.println("========================================");
            System.out.println("ConfigManager: Loading configuration from:");
            System.out.println("  " + configSource);
            System.out.println("========================================");

            if (input != null) {
                props.load(input);
                input.close();
            } else {
                System.err.println("No configuration file found, using defaults");
                setDefaults(props);
            }

            // Override with system properties if set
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

    private void setDefaults(Properties props) {
        // Master defaults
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
        props.setProperty("connection.timeout", "10000");
        props.setProperty("connection.retry.max", "3");
        props.setProperty("connection.retry.delay", "3000");

        // Thread pool defaults
        props.setProperty("thread.pool.size", "10");

        // Replication defaults
        props.setProperty("replication.factor", "3");
    }

    // Getter methods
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
        return getInt("connection.timeout", 10000);
    }

    public int getMaxRetries() {
        return getInt("connection.retry.max", 3);
    }

    public int getRetryDelay() {
        return getInt("connection.retry.delay", 3000);
    }

    public int getThreadPoolSize() {
        return getInt("thread.pool.size", 10);
    }

    public String getLogLevel() {
        return properties.getProperty("logging.level", "INFO");
    }

    public int getReplicationFactor() {
        return getInt("replication.factor", 3);
    }

    private int getInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(properties.getProperty(key, String.valueOf(defaultValue)));
        } catch (NumberFormatException e) {
            System.err.println("Invalid integer value for " + key + ", using default: " + defaultValue);
            return defaultValue;
        }
    }

    public String getString(String key, String defaultValue) {
        return properties.getProperty(key, defaultValue);
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        return Boolean.parseBoolean(properties.getProperty(key, String.valueOf(defaultValue)));
    }

    // Debug main method
    public static void main(String[] args) {
        ConfigManager config = ConfigManager.getInstance();
        System.out.println("=== Configuration Debug ===");
        System.out.println("Master port: " + config.getMasterPort());
        System.out.println("Worker count: " + config.getWorkerCount());
        for (int i = 0; i < config.getWorkerCount(); i++) {
            System.out.println("Worker " + i + " host: " + config.getWorkerHost(i) + " port: " + config.getWorkerPort(i));
        }
        System.out.println("Reducer count: " + config.getReducerCount());
        for (int i = 0; i < config.getReducerCount(); i++) {
            System.out.println("Reducer " + i + " host: " + config.getReducerHost(i) + " port: " + config.getReducerPort(i));
        }
    }
}
