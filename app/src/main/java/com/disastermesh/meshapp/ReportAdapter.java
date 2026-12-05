package com.disastermesh.meshapp;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * ReportAdapter — RecyclerView adapter for displaying emergency reports.
 *
 * <p>Rows are tappable: the Control room uses the click to resolve or reopen a
 * report, which is then relayed and uploaded like any other change.
 */
public class ReportAdapter extends RecyclerView.Adapter<ReportAdapter.ReportViewHolder> {

    public interface OnReportClickListener {
        void onReportClick(Message report);
    }

    private final List<Message> reports = new ArrayList<>();
    private final SimpleDateFormat timeFormat =
            new SimpleDateFormat("HH:mm dd/MM", Locale.getDefault());

    private OnReportClickListener listener;

    public void setOnReportClickListener(OnReportClickListener listener) {
        this.listener = listener;
    }

    @NonNull
    @Override
    public ReportViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_report, parent, false);
        return new ReportViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ReportViewHolder holder, int position) {
        Message report = reports.get(position);
        holder.bind(report, timeFormat);
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onReportClick(report);
            }
        });
    }

    @Override
    public int getItemCount() {
        return reports.size();
    }

    public void updateReports(List<Message> newReports) {
        reports.clear();
        if (newReports != null) {
            reports.addAll(newReports);
        }
        notifyDataSetChanged();
    }

    static class ReportViewHolder extends RecyclerView.ViewHolder {
        private final TextView tvType;
        private final TextView tvUrgency;
        private final TextView tvStatus;
        private final TextView tvDescription;
        private final TextView tvOrigin;
        private final TextView tvTime;

        ReportViewHolder(@NonNull View itemView) {
            super(itemView);
            tvType = itemView.findViewById(R.id.tvReportType);
            tvUrgency = itemView.findViewById(R.id.tvReportUrgency);
            tvStatus = itemView.findViewById(R.id.tvReportStatus);
            tvDescription = itemView.findViewById(R.id.tvReportDescription);
            tvOrigin = itemView.findViewById(R.id.tvReportOrigin);
            tvTime = itemView.findViewById(R.id.tvReportTime);
        }

        void bind(Message report, SimpleDateFormat timeFormat) {
            String type = report.getType() != null ? report.getType() : "NEED";
            tvType.setText("RESOURCE".equalsIgnoreCase(type) ? "RESOURCE" : "NEED");
            if ("RESOURCE".equalsIgnoreCase(type)) {
                tvType.setBackgroundColor(ContextCompat.getColor(itemView.getContext(), R.color.type_resource));
            } else {
                tvType.setBackgroundColor(ContextCompat.getColor(itemView.getContext(), R.color.type_need));
            }

            int urgency = report.getUrgency();
            tvUrgency.setText("U" + urgency);
            tvUrgency.setBackgroundColor(getUrgencyColor(urgency));

            boolean resolved = "RESOLVED".equalsIgnoreCase(report.getStatus());
            tvStatus.setText(resolved ? "RESOLVED" : "OPEN");
            tvStatus.setTextColor(ContextCompat.getColor(itemView.getContext(),
                    resolved ? R.color.status_connected : R.color.status_disconnected));

            tvDescription.setText(report.getDescription() != null ? report.getDescription() : "No description");

            String origin = report.getOriginDeviceId() != null ? report.getOriginDeviceId() : "unknown";
            if (origin.length() > 16) {
                origin = origin.substring(0, 16) + "…";
            }
            tvOrigin.setText("From: " + origin);

            if (report.getTimestamp() > 0) {
                tvTime.setText(timeFormat.format(new Date(report.getTimestamp())));
            } else {
                tvTime.setText("--:--");
            }
        }

        private int getUrgencyColor(int urgency) {
            int resId;
            switch (urgency) {
                case 1: resId = R.color.urgency_low; break;
                case 2: resId = R.color.urgency_moderate; break;
                case 3: resId = R.color.urgency_high; break;
                case 4: resId = R.color.urgency_critical; break;
                case 5: resId = R.color.urgency_life_threatening; break;
                default: resId = R.color.urgency_high; break;
            }
            return ContextCompat.getColor(itemView.getContext(), resId);
        }
    }
}
