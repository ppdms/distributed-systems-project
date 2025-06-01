package com.fooddelivery.network;

import com.fooddelivery.BuildConfig;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.util.Log;

import models.Order;
import protocol.Request;
import protocol.Response;

public class ApiClient {
    private static final String TAG = "ApiClient";
    private static final String SERVER_ADDRESS = BuildConfig.SERVER_HOST;
    private static final int SERVER_PORT = BuildConfig.SERVER_PORT;
    private static final int CONNECTION_TIMEOUT = BuildConfig.CONNECTION_TIMEOUT;
    private static ApiClient instance;
    private final ExecutorService executor;

    private ApiClient() {
        executor = Executors.newSingleThreadExecutor();
    }

    public static synchronized ApiClient getInstance() {
        if (instance == null) {
            instance = new ApiClient();
        }
        return instance;
    }

    /**
     * Sends a request to the server and returns a CompletableFuture for the response.
     * This method uses a separate thread to handle network operations.
     */
    public CompletableFuture<Response> sendRequest(Request request) {
        return CompletableFuture.supplyAsync(() -> {
            Socket socket = null;
            try {
                Log.d(TAG, "Attempting to connect to " + SERVER_ADDRESS + ":" + SERVER_PORT);
                socket = new Socket(SERVER_ADDRESS, SERVER_PORT);
                socket.setSoTimeout(CONNECTION_TIMEOUT);
                Log.d(TAG, "Connected successfully, sending request...");

                try (ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
                    ObjectInputStream in = new ObjectInputStream(socket.getInputStream())) {

                    out.writeObject(request);
                    out.flush();

                    Response response = (Response) in.readObject();
                    Log.d(TAG, "Received response: " + response.getStatus());
                    return response;

                } catch (Exception e) {
                    Log.e(TAG, "Error processing request: " + e.getMessage(), e);
                    throw e;
                }

            } catch (Exception e) {
                Log.e(TAG, "Network error: " + e.getMessage(), e);
                e.printStackTrace();
                return new Response("ERROR", "Network error: " + e.getMessage(), null);
            } finally {
                if (socket != null) {
                    try {
                        socket.close();
                    } catch (Exception e) {
                        Log.w(TAG, "Error closing socket", e);
                        e.printStackTrace();
                    }
                }
            }
        }, executor);
    }

    /**
     * Fetches all products from the server.
     * Returns a CompletableFuture that resolves to a list of products.
     */
    public CompletableFuture<List<Map<String, Object>>> getAllStores() {
        Request request = new Request("QUERY_OPERATION", "GET_ALL_STORES");
        return sendRequest(request).thenApply(response -> {
            if ("OK".equals(response.getStatus())) {
                try {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> stores = (List<Map<String, Object>>) response.getData();
                    return stores;
                } catch (ClassCastException e) {
                    e.printStackTrace();
                    return null;
                }
            }
            return null;
        });
    }

    /**
     * Fetches a specific store by its name.
     * Returns a CompletableFuture that resolves to the store details.
     */
    public CompletableFuture<Map<String, Object>> getStore(String storeName) {
        Request request = new Request("QUERY_OPERATION", "GET_STORE_" + storeName);
        return sendRequest(request).thenApply(response -> {
            if ("OK".equals(response.getStatus())) {
                try {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> store = (Map<String, Object>) response.getData();
                    return store;
                } catch (ClassCastException e) {
                    e.printStackTrace();
                    return null;
                }
            }
            return null;
        });
    }

    /**
     * Filters stores based on the provided criteria.
     * Returns a CompletableFuture that resolves to a list of stores matching the criteria.
     */
    public CompletableFuture<List<Map<String, Object>>> filterStores(Map<String, Object> criteria) {
        Request request = new Request("FILTER_STORES", criteria);
        return sendRequest(request).thenApply(response -> {
            if ("OK".equals(response.getStatus())) {
                try {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> stores = (List<Map<String, Object>>) response.getData();
                    return stores;
                } catch (ClassCastException e) {
                    e.printStackTrace();
                    return null;
                }
            }
            return null;
        });
    }

    /**
     * Submits an order to the server.
     * Returns a CompletableFuture that resolves to the response from the server.
     */
    public CompletableFuture<Response> submitOrder(Order order) {
        Request request = new Request("ORDER_PROCESSING", order);
        return sendRequest(request);
    }

    /**
     * Gets an image from the server as a byte array.
     * Returns a CompletableFuture that resolves to the image data.
     */
    public CompletableFuture<byte[]> getImage(String imagePath) {
        Request request = new Request("GET_IMAGE", imagePath);
        return sendRequest(request).thenApply(response -> {
            if ("OK".equals(response.getStatus())) {
                try {
                    byte[] imageData = (byte[]) response.getData();
                    return imageData;
                } catch (ClassCastException e) {
                    Log.e(TAG, "Error casting image data: " + e.getMessage());
                    return null;
                }
            } else {
                Log.w(TAG, "Failed to get image: " + response.getMessage());
                return null;
            }
        });
    }

    /**
     * Shutdown the API client and clean up resources.
     */
    public void shutdown() {
        if (executor != null && !executor.isShutdown()) {
            executor.shutdown();
        }
    }
}
