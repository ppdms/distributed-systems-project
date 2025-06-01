package protocol;

/**
 * Enum defining all possible request types in the system.
 * Using enums instead of string constants provides type safety and prevents typos.
 */
public enum RequestType {
    // Store operations
    STORE_OPERATION("STORE_OPERATION"),
    
    // Product operations  
    PRODUCT_OPERATION("PRODUCT_OPERATION"),
    
    // Query operations
    QUERY_OPERATION("QUERY_OPERATION"),
    
    // MapReduce operations
    MAP_TASK("MAP_TASK"),
    REDUCE_TASK("REDUCE_TASK"),
    
    // Order operations
    ORDER_PROCESSING("ORDER_PROCESSING"),
    
    // Analysis operations
    PRODUCT_SALES_ANALYSIS("PRODUCT_SALES_ANALYSIS"),
    FILTER_STORES("FILTER_STORES"),
    
    // Aggregation operations
    AGGREGATE_SALES_PRODUCT("AGGREGATE_SALES_PRODUCT"),
    AGGREGATE_SALES_STORE("AGGREGATE_SALES_STORE"),
    
    // System operations
    HEALTH_CHECK("HEALTH_CHECK"),
    STATUS("STATUS"),
    
    // Image operations
    GET_IMAGE("GET_IMAGE");
    
    private final String value;
    
    RequestType(String value) {
        this.value = value;
    }
    
    public String getValue() {
        return value;
    }
    
    /**
     * Get RequestType from string value.
     * Returns null if no matching type is found.
     */
    public static RequestType fromString(String value) {
        if (value == null) {
            return null;
        }
        
        for (RequestType type : RequestType.values()) {
            if (type.value.equals(value)) {
                return type;
            }
        }
        return null;
    }
    
    @Override
    public String toString() {
        return value;
    }
} 