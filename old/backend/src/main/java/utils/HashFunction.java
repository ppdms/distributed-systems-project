package utils;

public class HashFunction {
    public static int hash(String key, int numberOfNodes) {
        return Math.abs(key.hashCode()) % numberOfNodes;
    }
}
