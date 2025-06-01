package com.fooddelivery.activities;

import android.content.Intent;
import android.location.Location;
import android.os.Bundle;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;

import com.fooddelivery.R;
import com.fooddelivery.network.ApiClient;
import com.fooddelivery.utils.LocationUtils;

import java.util.List;
import java.util.Map;

public class StoreMapActivity extends AppCompatActivity {
    private WebView webView;
    private Button btnBackToList;
    private ApiClient apiClient;
    private Location userLocation;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_store_map);

        initViews();
        apiClient = ApiClient.getInstance();
        
        // Get user location
        userLocation = LocationUtils.getLastKnownLocation(this);
        if (userLocation == null) {
            userLocation = LocationUtils.getDefaultLocation();
        }

        setupWebView();
        loadStoresAndDisplayMap();

        btnBackToList.setOnClickListener(v -> {
            Intent intent = new Intent(this, FilterStoresActivity.class);
            startActivity(intent);
            finish();
        });
    }

    private void initViews() {
        webView = findViewById(R.id.webview_map);
        btnBackToList = findViewById(R.id.btn_back_to_list);
    }

    private void setupWebView() {
        WebSettings webSettings = webView.getSettings();
        webSettings.setJavaScriptEnabled(true);
        webSettings.setBuiltInZoomControls(true);
        webSettings.setDisplayZoomControls(false);
    }

    private void loadStoresAndDisplayMap() {
        apiClient.getAllStores().thenAccept(stores -> {
            runOnUiThread(() -> {
                if (stores != null && !stores.isEmpty()) {
                    displayMap(stores);
                } else {
                    Toast.makeText(this, "No stores to display", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void displayMap(List<Map<String, Object>> stores) {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html>");
        html.append("<html>");
        html.append("<head>");
        html.append("<meta name='viewport' content='width=device-width, initial-scale=1.0'>");
        html.append("<title>Store Locations</title>");
        html.append("<style>");
        html.append("body { margin: 0; padding: 10px; font-family: Arial, sans-serif; }");
        html.append("#map { width: 100%; height: 400px; border: 1px solid #ccc; }");
        html.append(".store-info { margin: 10px 0; padding: 10px; border: 1px solid #ddd; border-radius: 5px; }");
        html.append(".store-name { font-weight: bold; font-size: 16px; }");
        html.append(".store-details { color: #666; margin-top: 5px; }");
        html.append(".distance { color: #007bff; font-weight: bold; }");
        html.append(".store-logo-marker { border-radius: 50%; border: 2px solid white; box-shadow: 0 2px 4px rgba(0,0,0,0.3); }");
        html.append("</style>");
        html.append("</head>");
        html.append("<body>");
        
        // Interactive map with store markers using Leaflet
        html.append("<link rel='stylesheet' href='https://unpkg.com/leaflet@1.7.1/dist/leaflet.css' />");
        html.append("<script src='https://unpkg.com/leaflet@1.7.1/dist/leaflet.js'></script>");
        html.append("<div id='map'></div>");
        html.append("<script>");
        html.append("var map = L.map('map').setView([").append(userLocation.getLatitude()).append(", ").append(userLocation.getLongitude()).append("], 13);");
        html.append("L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {");
        html.append("attribution: '© OpenStreetMap contributors'");
        html.append("}).addTo(map);");
        
        // Add user location marker with a blue circle
        html.append("L.circleMarker([").append(userLocation.getLatitude()).append(", ").append(userLocation.getLongitude()).append("], {");
        html.append("color: 'white',");
        html.append("fillColor: '#007bff',");
        html.append("fillOpacity: 0.8,");
        html.append("radius: 10,");
        html.append("weight: 3");
        html.append("}).addTo(map).bindPopup('Your Location');");
        
        // Add store markers
        for (Map<String, Object> store : stores) {
            String storeName = (String) store.get("storeName");
            String category = (String) store.get("foodCategory");
            String priceCategory = (String) store.get("priceCategory");
            String storeLogo = (String) store.get("storeLogo");
            double storeLat = ((Number) store.get("latitude")).doubleValue();
            double storeLon = ((Number) store.get("longitude")).doubleValue();
            
            double distance = LocationUtils.calculateDistance(
                userLocation.getLatitude(), userLocation.getLongitude(),
                storeLat, storeLon
            );
            
            // For now, use default markers since WebView can't easily access socket-loaded images
            // TODO: Implement custom marker icons by encoding images as base64 data URLs
            html.append("L.marker([").append(storeLat).append(", ").append(storeLon).append("])");
            
            html.append(".addTo(map)");
            html.append(".bindPopup('<b>").append(storeName.replace("'", "\\'")).append("</b><br>");
            html.append("Category: ").append(category).append("<br>");
            if (priceCategory != null && !"UNKNOWN".equals(priceCategory)) {
                html.append("Price: ").append(priceCategory).append("<br>");
            }
            html.append("Distance: ").append(LocationUtils.formatDistance(distance)).append("');");
        }
        
        html.append("</script>");
        
        html.append("<h3>Stores Near You</h3>");
        
        // Add store list with distances
        for (Map<String, Object> store : stores) {
            String storeName = (String) store.get("storeName");
            String category = (String) store.get("foodCategory");
            String priceCategory = (String) store.get("priceCategory");
            Object starsObj = store.get("stars");
            Object votesObj = store.get("noOfVotes");
            
            double storeLat = ((Number) store.get("latitude")).doubleValue();
            double storeLon = ((Number) store.get("longitude")).doubleValue();
            
            double distance = LocationUtils.calculateDistance(
                userLocation.getLatitude(), userLocation.getLongitude(),
                storeLat, storeLon
            );
            
            html.append("<div class='store-info'>");
            // Show store name with price category
            String displayName = storeName;
            if (priceCategory != null && !"UNKNOWN".equals(priceCategory)) {
                displayName += " (" + priceCategory + ")";
            }
            html.append("<div class='store-name'>").append(displayName).append("</div>");
            html.append("<div class='store-details'>");
            html.append("Category: ").append(category).append("<br>");
            
            if (starsObj != null) {
                double stars = ((Number) starsObj).doubleValue();
                html.append("Rating: ").append(String.format("%.1f", stars));
                if (votesObj != null) {
                    int votes = ((Number) votesObj).intValue();
                    html.append(" (").append(votes).append(" votes)");
                }
                html.append("<br>");
            }
            
            html.append("<span class='distance'>Distance: ")
                .append(LocationUtils.formatDistance(distance))
                .append("</span><br>");
            html.append("Location: ").append(String.format("%.4f, %.4f", storeLat, storeLon));
            html.append("</div>");
            html.append("</div>");
        }
        
        html.append("</body>");
        html.append("</html>");

        webView.loadDataWithBaseURL(null, html.toString(), "text/html", "UTF-8", null);
    }
}