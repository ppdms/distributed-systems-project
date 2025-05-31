package utils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/*
 * JsonParser is a utility class for parsing JSON files.
 * It provides methods to read and parse JSON files into JSONObject or JSONArray.
 */
public class JsonParser {

    /**
     * Parses a JSON file and returns a JSONObject
     */
    public static JSONObject parseJsonFile(String filePath) throws IOException {
        try {
            System.out.println("JsonParser: Attempting to read file: " + filePath);

            // Normalize the file path for cross-platform compatibility
            File file = new File(filePath);
            Path path = file.toPath().normalize();

            // System.out.println("JsonParser: Normalized path: " + path.toString());
            // System.out.println("JsonParser: File exists: " + Files.exists(path));
            // System.out.println("JsonParser: File readable: " + Files.isReadable(path));
            // System.out.println("JsonParser: File size: " + (Files.exists(path) ? Files.size(path) : "N/A"));

            if (!Files.exists(path)) {
                throw new IOException("File does not exist: " + path.toString());
            }

            if (!Files.isReadable(path)) {
                throw new IOException("File is not readable: " + path.toString());
            }

            // Read file content with explicit charset
            byte[] bytes = Files.readAllBytes(path);
            String content = new String(bytes, StandardCharsets.UTF_8);

            // System.out.println("JsonParser: Content length: " + content.length());
            // System.out.println("JsonParser: Content preview (first 200 chars): " + 
            //                 content.substring(0, Math.min(200, content.length())));
            // System.out.println("JsonParser: Contains 'priceCategory': " + content.contains("priceCategory"));

            if (content.trim().isEmpty()) {
                throw new IOException("File is empty: " + path.toString());
            }

            // Parse JSON
            JSONObject jsonObject = new JSONObject(content);
            // System.out.println("JsonParser: Successfully parsed JSON with keys: " + jsonObject.keySet());

            return jsonObject;

        } catch (IOException e) {
            System.err.println("JsonParser IOException: " + e.getMessage());
            throw e;
        } catch (Exception e) {
            System.err.println("JsonParser Exception: " + e.getMessage());
            e.printStackTrace();
            throw new IOException("Failed to parse JSON file: " + filePath + " - " + e.getMessage(), e);
        }
    }

    /**
     * Parses a JSON array file and returns a JSONArray
     */
    public static JSONArray parseJsonArrayFile(String filePath) throws IOException {
        try {
            System.out.println("JsonParser: Parsing JSON array from: " + filePath);

            // Normalize the file path for cross-platform compatibility
            File file = new File(filePath);
            Path path = file.toPath().normalize();

            if (!Files.exists(path)) {
                throw new IOException("File does not exist: " + path.toString());
            }

            // Read file content with explicit charset
            byte[] bytes = Files.readAllBytes(path);
            String content = new String(bytes, StandardCharsets.UTF_8);

            if (content.trim().isEmpty()) {
                throw new IOException("File is empty: " + path.toString());
            }

            JSONArray jsonArray = new JSONArray(content);
            // System.out.println("JsonParser: Successfully parsed JSON array with " + jsonArray.length() + " elements");

            return jsonArray;

        } catch (Exception e) {
            System.err.println("JsonParser error parsing array: " + e.getMessage());
            throw new IOException("Failed to parse JSON array file: " + filePath, e);
        }
    }
}
