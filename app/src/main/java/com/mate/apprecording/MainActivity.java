package com.mate.apprecording;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.widget.Button;
import android.widget.TextView;

import com.google.android.material.navigation.NavigationView;

import androidx.navigation.NavController;
import androidx.navigation.Navigation;
import androidx.navigation.ui.AppBarConfiguration;
import androidx.navigation.ui.NavigationUI;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.appcompat.app.AppCompatActivity;

import com.mate.apprecording.databinding.ActivityMainBinding;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;

public class MainActivity extends AppCompatActivity {

    private AppBarConfiguration mAppBarConfiguration;
    private TextView jsonTextView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ActivityMainBinding binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        setSupportActionBar(binding.appBarMain.toolbar);
        DrawerLayout drawer = binding.drawerLayout;
        NavigationView navigationView = binding.navView;
        // Passing each menu ID as a set of Ids because each
        // menu should be considered as top level destinations.
        mAppBarConfiguration = new AppBarConfiguration.Builder(R.id.nav_home, R.id.nav_gallery, R.id.nav_slideshow).setOpenableLayout(drawer).build();
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        NavigationUI.setupActionBarWithNavController(this, navController, mAppBarConfiguration);
        NavigationUI.setupWithNavController(navigationView, navController);

        jsonTextView = findViewById(R.id.jsonTextView);

        // Clear JSON file when app opens
        clearJsonFile();

        // Start the user activity logging service
        startService(new Intent(this, UserInteractionService.class));

        // "Go to Accessibility Settings" button
        Button btnAccessibility = findViewById(R.id.btnAccessibility);
        btnAccessibility.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            startActivity(intent);
        });

        Button btnShowJson = findViewById(R.id.btnShowJson);
        btnShowJson.setOnClickListener(v -> showJsonData());

        Button btnClearJson = findViewById(R.id.btnClearJson);
        btnClearJson.setOnClickListener(v -> clearJsonFile());
    }

    private void showJsonData() {
        File file = new File(getFilesDir(), "user_interactions.json");
        if (!file.exists()) {
            jsonTextView.setText(getString(R.string.error_show_json_no_data));
            return;
        }

        StringBuilder jsonString = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                jsonString.append(line);
            }
            jsonTextView.setText(jsonString.toString());
        } catch (IOException e) {
            jsonTextView.setText(getString(R.string.error_show_json_fail_read));
            Log.e("MainActivity", "Failed to read JSON file!", e);
        }
    }

    private void clearJsonFile() {
        File file = new File(getFilesDir(), "user_interactions.json");
        if (file.exists()) {
            boolean deleted = file.delete();
            if (deleted) {
                Log.d("MainActivity", "The JSON file has been cleaned.");
                jsonTextView.setText(getString(R.string.error_show_json_no_data));
            }
            else {
                Log.e("MainActivity", "Failed to clear JSON file!");
            }
        }
        else {
            jsonTextView.setText(getString(R.string.error_show_json_no_data));
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        return NavigationUI.navigateUp(navController, mAppBarConfiguration) || super.onSupportNavigateUp();
    }
}