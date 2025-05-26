package com.fooddelivery.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.TextView;

import com.fooddelivery.R;

import java.util.List;
import java.util.Map;

public class CartAdapter extends BaseAdapter {
    private Context context;
    private List<Map<String, Object>> cartItems;
    private OnQuantityChangeListener quantityChangeListener;

    public interface OnQuantityChangeListener {
        void onQuantityChanged(String productName, int newQuantity);
    }

    public CartAdapter(Context context, List<Map<String, Object>> cartItems) {
        this.context = context;
        this.cartItems = cartItems;
    }

    public void setOnQuantityChangeListener(OnQuantityChangeListener listener) {
        this.quantityChangeListener = listener;
    }

    public void updateItems(List<Map<String, Object>> newItems) {
        this.cartItems.clear();
        this.cartItems.addAll(newItems);
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return cartItems.size();
    }

    @Override
    public Object getItem(int position) {
        return cartItems.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            LayoutInflater inflater = (LayoutInflater) context.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
            convertView = inflater.inflate(R.layout.item_cart, parent, false);
        }

        Map<String, Object> item = cartItems.get(position);
        String productName = (String) item.get("productName");
        double price = ((Number) item.get("price")).doubleValue();
        int quantity = (Integer) item.get("quantity");

        TextView tvProductName = convertView.findViewById(R.id.tv_product_name);
        TextView tvProductPrice = convertView.findViewById(R.id.tv_product_price);
        TextView tvQuantity = convertView.findViewById(R.id.tv_quantity);
        Button btnMinus = convertView.findViewById(R.id.btn_minus);
        Button btnPlus = convertView.findViewById(R.id.btn_plus);

        tvProductName.setText(productName);
        tvProductPrice.setText(String.format("$%.2f each", price));
        tvQuantity.setText(String.valueOf(quantity));

        // Set up plus button
        btnPlus.setOnClickListener(v -> {
            if (quantityChangeListener != null) {
                quantityChangeListener.onQuantityChanged(productName, quantity + 1);
            }
        });

        // Set up minus button
        btnMinus.setOnClickListener(v -> {
            if (quantityChangeListener != null && quantity > 0) {
                quantityChangeListener.onQuantityChanged(productName, quantity - 1);
            }
        });

        return convertView;
    }
}
