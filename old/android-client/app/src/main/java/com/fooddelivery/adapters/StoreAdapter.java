package com.fooddelivery.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import com.fooddelivery.models.Store;

import java.util.List;

public class StoreAdapter extends ArrayAdapter<Store> {
    private final Context context;
    private final List<Store> stores;

    public StoreAdapter(Context context, List<Store> stores) {
        super(context, R.layout.store_item, stores);
        this.context = context;
        this.stores = stores;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        LayoutInflater inflater = (LayoutInflater) context.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
        View rowView = inflater.inflate(R.layout.store_item, parent, false);

        TextView storeNameTextView = rowView.findViewById(R.id.store_name);
        TextView storeCategoryTextView = rowView.findViewById(R.id.store_category);
        TextView storeRatingTextView = rowView.findViewById(R.id.store_rating);

        Store store = stores.get(position);
        storeNameTextView.setText(store.getStoreName());
        storeCategoryTextView.setText(store.getFoodCategory());
        storeRatingTextView.setText(String.valueOf(store.getStars()));

        return rowView;
    }
}