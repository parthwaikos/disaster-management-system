package com.disastermesh.meshapp;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * ReportAdapter — RecyclerView adapter for displaying emergency reports.
 *
 * Displays MessageDTO objects from CloudSync in a card-based list.
 * Shows type badge, urgency level, status, description, origin device, and time.
 */
public class ReportAdapter extends RecyclerView.Adapter<ReportAdapter.ReportViewHolder> {

    private final List<CloudSync.MessageDTO> reports = new ArrayList<>();
    private final SimpleDateFormat timeFormat =
            new SimpleDateFormat("HH:mm dd/MM", Locale.getDefault());

    @NonNull
    @Override
    public ReportViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_report, parent, false);
        return new ReportViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ReportViewHolder holder, int position) {
        CloudSync.MessageDTO report = reports.get(position);
        holder.bind(report);
    }

    @Override
    public int getItemCount() {
        return reports.size();
    }

    /**
     * Update the adapter's data and refresh the list.
     */
    public void updateReports(List<CloudSync.MessageDTO> newReports) {
        reports.clear();
        if (newReports != null) {
            reports.addAll(newReports);
        }
        notifyDataSetChanged();
    }

    /**
     * Add a single report to the list.
     */
    public void addReport(CloudSync.MessageDTO report) {
        reports.add(0, report); // Add to top
        notifyItemInserted(0);
    }

    /**
     * Get all current reports.
     */
    public List<CloudSync.MessageDTO> getReports() {
        return new ArrayList<>(reports);
    }

    // ========== ViewHolder ==========

    static class ReportViewHolder extends RecyclerView.ViewHolder {
        private final TextView tvType;
        private final TextView tvUrgency;
        private final TextView tvStatus;
        private final TextView tvDescription;
        private final TextView tvOrigin;
        private final TextView tvTime;
        private final SimpleDateFormat timeFormat =
                new SimpleDateFormat("HH:mm dd/MM", Locale.getDefault());

        ReportViewHolder(@NonNull View itemView) {
            super(itemView);
            tvType = itemView.findViewById(R.id.tvReportType);
            tvUrgency = itemView.findViewById(R.id.tvReportUrgency);
            tvStatus = itemView.findViewById(R.id.tvReportStatus);
            tvDescription = itemView.findViewById(R.id.tvReportDescription);
            tvOrigin = itemView.findViewById(R.id.tvReportOrigin);
            tvTime = itemView.findViewById(R.id.tvReportTime);
        }

        void bind(CloudSync.MessageDTO report) {
            // Type badge
            tvType.setText(report.type != null ? report.type : "NEED");
            if ("RESOURCE".equals(report.type)) {
                tvType.setBackgroundColor(itemView.getContext()
                        .getResources().getColor(R.color.type_resource));
            } else {
                tvType.setBackgroundColor(itemView.getContext()
                        .getResources().getColor(R.color.type_need));
            }

            // Urgency badge
            tvUrgency.setText("Urgency: " + report.urgency);
            tvUrgency.setBackgroundColor(getUrgencyColor(report.urgency));

            // Status
            tvStatus.setText(report.status != null ? report.status : "OPEN");

            // Description
            tvDescription.setText(report.description != null ?
                    report.description : "No description");

            // Origin device
            String origin = report.originDeviceId != null ?
                    report.originDeviceId : "unknown";
            if (origin.length() > 16) {
                origin = origin.substring(0, 16) + "...";
            }
            tvOrigin.setText("From: " + origin);

            // Time
            if (report.timestamp > 0) {
                tvTime.setText(timeFormat.format(new Date(report.timestamp)));
            } else {
                tvTime.setText("--:--");
            }
        }

        private int getUrgencyColor(int urgency) {
            switch (urgency) {
                case 1: return itemView.getContext().getResources()
                        .getColor(R.color.urgency_low);
                case 2: return itemView.getContext().getResources()
                        .getColor(R.color.urgency_moderate);
                case 3: return itemView.getContext().getResources()
                        .getColor(R.color.urgency_high);
                case 4: return itemView.getContext().getResources()
                        .getColor(R.color.urgency_critical);
                case 5: return itemView.getContext().getResources()
                        .getColor(R.color.urgency_life_threatening);
                default: return itemView.getContext().getResources()
                        .getColor(R.color.urgency_high);
            }
        }
    }
}
