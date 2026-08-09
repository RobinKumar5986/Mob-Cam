package com.kgjr.mobcam.adapters;

import android.content.res.ColorStateList;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.imageview.ShapeableImageView;
import com.kgjr.mobcam.R;
import com.kgjr.mobcam.helpers.BackgroundItem;
import com.kgjr.mobcam.helpers.BackgroundOption;

import java.util.ArrayList;
import java.util.List;

public class BackgroundAdapter extends RecyclerView.Adapter<BackgroundAdapter.ViewHolder> {

    public interface OnBackgroundClickListener {
        void onBackgroundClicked(BackgroundItem item);
    }

    private final List<BackgroundItem> items = new ArrayList<>();
    private final OnBackgroundClickListener listener;
    private BackgroundOption selectedOption;

    public BackgroundAdapter(OnBackgroundClickListener listener) {
        this.listener = listener;
    }

    /** Replaces the full item list (call after adding/removing the custom photo). */
    public void submitItems(List<BackgroundItem> newItems) {
        items.clear();
        items.addAll(newItems);
        notifyDataSetChanged();
    }

    /** Updates which item shows the selection ring. */
    public void setSelected(BackgroundOption option) {
        this.selectedOption = option;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_background, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        BackgroundItem item = items.get(position);

        switch (item.type) {
            case PRESET:
                holder.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                holder.image.setPadding(0, 0, 0, 0);
                holder.image.setImageTintList(null); // real photo — never tint it
                holder.image.setImageResource(item.drawableRes);
                break;

            case CUSTOM:
                holder.image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                holder.image.setPadding(0, 0, 0, 0);
                holder.image.setImageTintList(null); // real photo — never tint it
                holder.image.setImageURI(Uri.parse(item.imageUri));
                break;

            case ADD:
            default:
                int pad = holder.itemView.getResources()
                        .getDimensionPixelSize(R.dimen.background_add_icon_padding);
                holder.image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                holder.image.setPadding(pad, pad, pad, pad);
                holder.image.setImageResource(R.drawable.ic_gallery_add);
                holder.image.setImageTintList(
                        ColorStateList.valueOf(ContextCompat.getColor(holder.itemView.getContext(), R.color.white)));
                break;
        }

        boolean isSelected = item.option != null && item.option == selectedOption;
        holder.ring.setVisibility(isSelected ? View.VISIBLE : View.INVISIBLE);

        holder.itemView.setOnClickListener(v -> listener.onBackgroundClicked(item));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        ShapeableImageView image;
        View ring;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            image = itemView.findViewById(R.id.img_background_item);
            ring = itemView.findViewById(R.id.ring_background_item);
        }
    }
}