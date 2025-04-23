package utils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;

/*
 * JsonParser is a utility class for parsing JSON files.
 * It provides methods to read and parse JSON files into JSONObject or JSONArray.
 */
public class JsonParser {

    public static JSONObject parseJsonFile(String filePath) throws IOException {
        String content = new String(Files.readAllBytes(Paths.get(filePath)));
        return new JSONObject(content);
    }

    public static JSONArray parseJsonArrayFile(String filePath) throws IOException {
        String content = new String(Files.readAllBytes(Paths.get(filePath)));
        return new JSONArray(content);
    }
}
