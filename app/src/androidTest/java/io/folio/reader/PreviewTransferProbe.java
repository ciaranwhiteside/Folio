package io.folio.reader;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Bundle;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Random;
import org.json.JSONObject;

// No app or test-framework symbols. Run the same probe against both R8 previews.
public final class PreviewTransferProbe extends Instrumentation {
    private static final String ID = "7cb56181-1c1e-4ef8-8773-1165b320743a";
    private static final String URL = "https://example.invalid/folio-upgrade.zim";
    private String phase;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        phase = args.getString("phase", "");
        start();
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Context app = getTargetContext();
            require("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE), "Emulator required");
            require(app.getSystemService(ConnectivityManager.class).getActiveNetwork() == null, "Offline only");
            SharedPreferences queue = app.getSharedPreferences("queue", Context.MODE_PRIVATE);
            File dir = new File(app.getFilesDir(), "transfers");
            File part = new File(dir, ID + ".part");
            File validator = new File(dir, ID + ".part.validator");
            if ("cancelled".equals(phase)) {
                require(!queue.contains(ID), "Transfer ticket remains");
                require(!part.exists() && !validator.exists(), "Partial data remains");
                result.putString("verified", phase);
                finish(Activity.RESULT_OK, result);
                return;
            }
            byte[] prefix = new byte[2_000_000];
            new Random(285).nextBytes(prefix);
            byte[] token = "\"folio-285\"".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if ("seed".equals(phase)) {
                require(queue.getAll().isEmpty(), "Use a fresh emulator with an empty queue");
                require(dir.isDirectory() || dir.mkdirs(), "Missing transfer directory");
                require(!part.exists() && !validator.exists(), "Fixture already present");
                JSONObject row = new JSONObject().put("source", URL).put("label", "Polar archive")
                    .put("bytes", 50_000_000).put("created", System.currentTimeMillis())
                    .put("wifi", true).put("reason", "Paused").put("generation", 4);
                require(queue.edit().putString(ID, row.toString()).commit(), "Could not seed queue");
                Files.write(part.toPath(), prefix, StandardOpenOption.CREATE_NEW);
                Files.write(validator.toPath(), token, StandardOpenOption.CREATE_NEW);
            }
            boolean resumed = "resumed".equals(phase);
            require(resumed || "seed".equals(phase) || "paused".equals(phase), "Unknown phase");
            JSONObject row = new JSONObject(queue.getString(ID, ""));
            require(URL.equals(row.getString("source")) && row.getLong("bytes") == 50_000_000 &&
                "Polar archive".equals(row.getString("label")), "Download identity changed");
            require(row.getBoolean("wifi"), "Lost unmetered restriction");
            require((resumed ? "" : "Paused").equals(row.getString("reason")), "Unexpected queue state");
            require(part.length() == prefix.length && Arrays.equals(prefix, Files.readAllBytes(part.toPath())),
                "Saved bytes changed");
            require(validator.length() == token.length && Arrays.equals(token, Files.readAllBytes(validator.toPath())),
                "Validator changed");
            result.putString("verified", phase);
            finish(Activity.RESULT_OK, result);
        } catch (Exception e) {
            result.putString("failure", e.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
