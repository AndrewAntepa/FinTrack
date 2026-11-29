package com.andrew.fintrack.v4.adapters;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.Goal;
import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.theme.ThemeManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Goal cards with priority badge, progress and required monthly pace. */
public final class GoalsAdapter extends RecyclerView.Adapter<GoalsAdapter.GoalHolder> {
    public interface Listener {
        void onGoalClick(Goal goal);
    }

    private final List<Goal> goals = new ArrayList<>();
    private final Listener listener;
    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

    public GoalsAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<Goal> newGoals) {
        goals.clear();
        if (newGoals != null) {
            goals.addAll(newGoals);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public GoalHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_goal_card, parent, false);
        return new GoalHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull GoalHolder holder, int position) {
        holder.bind(goals.get(position));
    }

    @Override
    public int getItemCount() {
        return goals.size();
    }

    final class GoalHolder extends RecyclerView.ViewHolder {
        private final TextView name;
        private final TextView priority;
        private final TextView target;
        private final TextView saved;
        private final TextView percent;
        private final ProgressBar progress;
        private final TextView date;
        private final TextView remaining;
        private final TextView pace;

        GoalHolder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.goalName);
            priority = itemView.findViewById(R.id.goalPriority);
            target = itemView.findViewById(R.id.goalTarget);
            saved = itemView.findViewById(R.id.goalSaved);
            percent = itemView.findViewById(R.id.goalPercent);
            progress = itemView.findViewById(R.id.goalProgress);
            date = itemView.findViewById(R.id.goalDate);
            remaining = itemView.findViewById(R.id.goalRemaining);
            pace = itemView.findViewById(R.id.goalPace);
        }

        void bind(Goal goal) {
            name.setText(goal.getName());
            target.setText("Цель: " + FormatUtil.money(goal.getTargetAmount()));
            saved.setText(FormatUtil.money(goal.getSavedAmount()));

            int percentValue = Math.max(0, Math.min(100, goal.getPercentCompleted()));
            percent.setText(percentValue + "%");
            progress.setProgress(percentValue);

            boolean completed = goal.isCompleted() || goal.getSavedAmount() >= goal.getTargetAmount();
            int progressColor = completed
                    ? ThemeManager.outline(itemView.getContext())
                    : ThemeManager.primary(itemView.getContext());
            progress.setProgressTintList(ColorStateList.valueOf(progressColor));

            priority.setText(goal.getPriorityLabel());
            int badgeColor;
            int badgeTextColor;
            if ("high".equalsIgnoreCase(goal.getPriority())) {
                badgeColor = ContextCompat.getColor(itemView.getContext(), R.color.warning_container);
                badgeTextColor = ContextCompat.getColor(itemView.getContext(),
                        R.color.warning_on_container);
            } else if ("low".equalsIgnoreCase(goal.getPriority())) {
                badgeColor = ThemeManager.surfaceVariant(itemView.getContext());
                badgeTextColor = ThemeManager.onSurfaceVariant(itemView.getContext());
            } else {
                badgeColor = ThemeManager.secondaryContainer(itemView.getContext());
                badgeTextColor = ThemeManager.onSecondaryContainer(itemView.getContext());
            }
            priority.setBackgroundTintList(ColorStateList.valueOf(badgeColor));
            priority.setTextColor(badgeTextColor);

            if (goal.getTargetDate() > 0) {
                date.setText("до " + dateFormat.format(new Date(goal.getTargetDate())));
            } else {
                date.setText("Без срока");
            }
            remaining.setText("Осталось " + FormatUtil.money(goal.getRemainingAmount()));

            if (completed) {
                pace.setText("Цель достигнута");
            } else if (goal.getTargetDate() <= 0) {
                pace.setText("Срок не задан");
            } else if (goal.getTargetDate() <= System.currentTimeMillis()) {
                pace.setText("Срок прошёл");
            } else {
                double days = (goal.getTargetDate() - System.currentTimeMillis())
                        / (1000.0 * 60 * 60 * 24);
                double months = Math.max(1.0, days / 30.4375);
                pace.setText("≈ " + FormatUtil.money(goal.getRemainingAmount() / months)
                        + "/мес до срока");
            }

            itemView.setOnClickListener(v -> listener.onGoalClick(goal));
        }
    }
}
