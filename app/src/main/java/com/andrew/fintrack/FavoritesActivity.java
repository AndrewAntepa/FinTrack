package com.andrew.fintrack;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textview.MaterialTextView;
import com.andrew.fintrack.sync.SyncRepository;

import java.util.List;

public class FavoritesActivity extends AppCompatActivity {
    private DB db;
    private SyncRepository syncRepository;
    private LinearLayout favoritesListContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_favorites);

        db = new DB(this);
        syncRepository = SyncRepository.getInstance(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        favoritesListContainer = findViewById(R.id.favoritesListContainer);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        favoritesListContainer.removeAllViews();
        List<FavoriteTransaction> favorites = db.getAllFavoriteTransactions();

        if (favorites.isEmpty()) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("У вас пока нет сохранённых шаблонов.\nВы можете сохранить любую частую операцию при её создании.");
            emptyView.setTextSize(14);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setPadding(0, 32, 0, 32);
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            favoritesListContainer.addView(emptyView);
            return;
        }

        for (FavoriteTransaction fav : favorites) {
            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, 12);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(14f);
            cardView.setCardElevation(1f);
            cardView.setStrokeWidth(1);
            cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

            LinearLayout layout = new LinearLayout(this);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setPadding(16, 16, 16, 16);

            // Title Row
            LinearLayout titleRow = new LinearLayout(this);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);

            MaterialTextView nameText = new MaterialTextView(this);
            nameText.setText("⭐ " + fav.getName());
            nameText.setTextSize(16);
            nameText.setTypeface(null, Typeface.BOLD);
            nameText.setTextColor(ContextCompat.getColor(this, R.color.text));
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            nameText.setLayoutParams(nLp);
            titleRow.addView(nameText);

            MaterialTextView amountText = new MaterialTextView(this);
            String sign = "income".equalsIgnoreCase(fav.getType()) ? "+ " : "− ";
            amountText.setText(sign + DB.money(fav.getAmount()));
            amountText.setTextSize(16);
            amountText.setTypeface(null, Typeface.BOLD);
            amountText.setTextColor(ContextCompat.getColor(this, "income".equalsIgnoreCase(fav.getType()) ? R.color.income_green : R.color.expense_red));
            titleRow.addView(amountText);

            layout.addView(titleRow);

            MaterialTextView subText = new MaterialTextView(this);
            subText.setText(fav.getCategory() + " • " + fav.getAccountName() +
                    (fav.getNote() != null && !fav.getNote().trim().isEmpty() ? " • " + fav.getNote() : ""));
            subText.setTextSize(13);
            subText.setTextColor(ContextCompat.getColor(this, R.color.muted));
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            sLp.setMargins(0, 4, 0, 0);
            subText.setLayoutParams(sLp);
            layout.addView(subText);

            // Action Buttons
            LinearLayout actionsRow = new LinearLayout(this);
            actionsRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            aLp.setMargins(0, 10, 0, 0);
            actionsRow.setLayoutParams(aLp);

            MaterialButton btnUse = new MaterialButton(this);
            btnUse.setText("Применить");
            btnUse.setOnClickListener(v -> {
                Intent intent = new Intent(this, AddTransactionActivity.class);
                intent.putExtra("extra_apply_favorite_id", fav.getId());
                startActivity(intent);
            });
            actionsRow.addView(btnUse);

            MaterialButton btnRename = new MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle);
            btnRename.setText("Переименовать");
            btnRename.setTextColor(ContextCompat.getColor(this, R.color.primary));
            btnRename.setOnClickListener(v -> showRenameDialog(fav));
            actionsRow.addView(btnRename);

            MaterialButton btnDelete = new MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle);
            btnDelete.setText("Удалить");
            btnDelete.setTextColor(ContextCompat.getColor(this, R.color.expense_red));
            btnDelete.setOnClickListener(v -> runAsync(
                    () -> syncRepository.deleteFavorite(fav.getId()),
                    () -> {
                        Toast.makeText(this, "Шаблон удалён", Toast.LENGTH_SHORT).show();
                        refresh();
                    }));
            actionsRow.addView(btnDelete);

            layout.addView(actionsRow);
            cardView.addView(layout);

            favoritesListContainer.addView(cardView);
        }
    }

    private void showRenameDialog(FavoriteTransaction fav) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Переименовать шаблон");

        final EditText input = new EditText(this);
        input.setText(fav.getName());
        builder.setView(input);

        builder.setPositiveButton("Сохранить", (dialog, which) -> {
            String newName = input.getText().toString().trim();
            if (!newName.isEmpty()) {
                runAsync(() -> syncRepository.updateFavorite(fav.getId(), newName, fav.getAmount(),
                                fav.getType(), fav.getCategory(), fav.getAccountId(),
                                fav.getNote(), fav.getSpendingType()),
                        () -> {
                            Toast.makeText(this, "Название обновлено", Toast.LENGTH_SHORT).show();
                            refresh();
                        });
            }
        });

        builder.setNegativeButton("Отмена", null);
        builder.show();
    }

    private void runAsync(Runnable action, Runnable onSuccess) {
        new Thread(() -> {
            try {
                action.run();
                runOnUiThread(onSuccess);
            } catch (Exception e) {
                runOnUiThread(() -> {
                    String message = e.getMessage();
                    Toast.makeText(this,
                            message == null || message.trim().isEmpty()
                                    ? "Не удалось сохранить шаблон" : message,
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }
}
