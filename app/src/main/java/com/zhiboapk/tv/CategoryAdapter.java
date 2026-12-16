package com.zhiboapk.tv;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CategoryAdapter extends RecyclerView.Adapter<CategoryAdapter.Holder> {
    public interface OnCategoryListener {
        void onCategoryFocused(String group);

        void onCategoryClick(String group);
    }

    private final List<String> groups = new ArrayList<>();
    private final Map<String, Integer> counts = new HashMap<>();
    private String selectedGroup = "全部";
    private final OnCategoryListener listener;

    public CategoryAdapter(OnCategoryListener listener) {
        this.listener = listener;
    }

    public void submit(List<String> names, Map<String, Integer> groupCounts, String selected) {
        groups.clear();
        if (names != null) groups.addAll(names);
        counts.clear();
        if (groupCounts != null) counts.putAll(groupCounts);
        selectedGroup = selected == null ? "全部" : selected;
        notifyDataSetChanged();
    }

    public void setSelected(String group) {
        String value = group == null ? "全部" : group;
        if (value.equals(selectedGroup)) return;
        int oldIndex = groups.indexOf(selectedGroup);
        int newIndex = groups.indexOf(value);
        selectedGroup = value;
        if (oldIndex >= 0) notifyItemChanged(oldIndex);
        if (newIndex >= 0) notifyItemChanged(newIndex);
    }

    public int getItemCount() {
        return groups.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_category, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        final String group = groups.get(position);
        boolean selected = group.equals(selectedGroup);
        holder.name.setText(group);
        Integer count = counts.get(group);
        holder.count.setText(count == null ? "" : String.valueOf(count));
        holder.name.setTextColor(selected ? 0xFFFFFFFF : 0xFFC5D5E6);
        holder.itemView.setSelected(selected);
        holder.itemView.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus && listener != null) listener.onCategoryFocused(group);
            }
        });
        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onCategoryClick(group);
            }
        });
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView count;

        Holder(View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.categoryItemName);
            count = itemView.findViewById(R.id.categoryItemCount);
        }
    }
}
