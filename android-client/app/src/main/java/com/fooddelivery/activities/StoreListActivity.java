package com.fooddelivery.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ListView;
import androidx.appcompat.app.AppCompatActivity;
import com.fooddelivery.R;
import com.fooddelivery.adapters.StoreAdapter;
import com.fooddelivery.models.Store;
import com.fooddelivery.network.TcpClient;
import java.util.List;

public class StoreListActivity extends AppCompatActivity {

    private ListView storeListView;
    private StoreAdapter storeAdapter;
    private List<Store> storeList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_store_list);

        storeListView = findViewById(R.id.storeListView);
        fetchStores();

        storeListView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Store selectedStore = storeList.get(position);
                Intent intent = new Intent(StoreListActivity.this, CartActivity.class);
                intent.putExtra("store", selectedStore);
                startActivity(intent);
            }
        });
    }

    private void fetchStores() {
        TcpClient tcpClient = new TcpClient();
        // Assume this method fetches the list of stores from the server
        storeList = tcpClient.getStores();
        storeAdapter = new StoreAdapter(this, storeList);
        storeListView.setAdapter(storeAdapter);
    }
}