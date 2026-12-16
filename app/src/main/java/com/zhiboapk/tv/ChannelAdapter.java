package com.zhiboapk.tv;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

public class ChannelAdapter extends RecyclerView.Adapter<ChannelAdapter.Holder> {
    public interface OnChannelClickListener {
        void onChannelClick(Channel channel, int position);
    }

    private final List<Channel> items = new ArrayList<>();
    private String currentId = "";
    private final OnChannelClickListener listener;

    public ChannelAdapter(OnChannelClickListener listener) {
        this.listener = listener;
        setHasStableIds(true);
    }

    public void submit(List<Channel> data, String currentChannelId) {
        items.clear();
        if (data != null) items.addAll(data);
        currentId = currentChannelId == null ? "" : currentChannelId;
        notifyDataSetChanged();
    }

    public void setCurrentId(String id) {
        currentId = id == null ? "" : id;
        notifyDataSetChanged();
    }

    public List<Channel> getItems() {
        return items;
    }

    @Override
    public long getItemId(int position) {
        return items.get(position).id.hashCode();
    }

    public int indexOfId(String id) {
        if (id == null) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (id.equals(items.get(i).id)) return i;
        }
        return -1;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_channel, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        final Channel c = items.get(position);
        final int pos = position;
        boolean playing = c.id.equals(currentId);
        holder.index.setText(playing ? "▶" : String.valueOf(position + 1));
        holder.name.setText(c.name);
        String group = c.group == null || c.group.isEmpty() ? "其他" : c.group;
        int count = c.sourceCount();
        holder.meta.setText(group + " · " + (count > 1 ? count + " 条线路" : "单线路"));
        holder.quality.setText(count > 1 ? count + "线" : "LIVE");
        holder.itemView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onChannelClick(c, pos);
            }
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView index;
        final TextView name;
        final TextView meta;
        final TextView quality;

        Holder(View itemView) {
            super(itemView);
            index = itemView.findViewById(R.id.channelIndex);
            name = itemView.findViewById(R.id.channelItemName);
            meta = itemView.findViewById(R.id.channelItemMeta);
            quality = itemView.findViewById(R.id.channelItemQuality);
        }
    }
}
