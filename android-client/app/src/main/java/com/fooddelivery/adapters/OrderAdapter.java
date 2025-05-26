package com.fooddelivery.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import models.Order;

import java.util.List;

public class OrderAdapter extends BaseAdapter {
    private Context context;
    private List<Order> orderList;

    public OrderAdapter(Context context, List<Order> orderList) {
        this.context = context;
        this.orderList = orderList;
    }

    @Override
    public int getCount() {
        return orderList.size();
    }

    @Override
    public Object getItem(int position) {
        return orderList.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            LayoutInflater inflater = (LayoutInflater) context.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
            convertView = inflater.inflate(android.R.layout.simple_list_item_2, parent, false);
        }

        TextView orderInfo = convertView.findViewById(android.R.id.text1);
        TextView orderDetails = convertView.findViewById(android.R.id.text2);

        Order order = orderList.get(position);

        orderInfo.setText("Order #" + order.getOrderId());
        orderDetails.setText(String.format("Store: %s - Total: $%.2f - Customer: %s", 
            order.getStoreId(),
            order.getTotalAmount(),
            order.getCustomerId()));

        return convertView;
    }
}
