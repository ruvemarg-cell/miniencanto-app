package ar.com.miniencanto.app;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

// Notificaciones de lo que hacen los demás (mismas reglas que sync.js → groupNotifs)
public class Avisos {
    static final String CANAL = "cambios";
    static final String PREFS = "avisos";
    static int nextId = (int) (System.currentTimeMillis() % 100000);

    static void canal(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CANAL, "Cambios del equipo", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Cuando alguien agrega, cambia o borra productos, mayoristas o calculadoras");
            c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
    }

    static void mostrar(Context c, String title, String body) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        canal(c);
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CANAL)
                .setSmallIcon(R.drawable.ic_notif)
                .setColor(0xFF1646AA)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(pi);
        try { NotificationManagerCompat.from(c).notify(nextId++, b.build()); } catch (SecurityException ignored) { }
    }

    static void programar(Context c) {
        PeriodicWorkRequest w = new PeriodicWorkRequest.Builder(Revisar.class, 15, TimeUnit.MINUTES)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build();
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("revisar-cambios", ExistingPeriodicWorkPolicy.KEEP, w);
    }

    static void guardarInfo(Context c, String json) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            double seen = new JSONObject(json).optDouble("seen", 0);
            double cur = Double.longBitsToDouble(p.getLong("seen", Double.doubleToLongBits(0)));
            p.edit().putString("info", json).putLong("seen", Double.doubleToLongBits(Math.max(seen, cur))).apply();
        } catch (Exception ignored) { }
    }
    static double visto(Context c) {
        return Double.longBitsToDouble(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("seen", Double.doubleToLongBits(0)));
    }

    // Última versión publicada: {tag, apk} (apk vacío si todavía no está armada). Sin la API de GitHub.
    static String[] ultimaVersion(String repo) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("https://github.com/" + repo + "/releases/latest").openConnection();
        c.setInstanceFollowRedirects(false); c.setConnectTimeout(15000); c.setReadTimeout(15000);
        c.getResponseCode();
        String loc = c.getHeaderField("Location"); c.disconnect();
        if (loc == null || !loc.contains("/releases/tag/")) throw new Exception("sin versiones");
        String tag = android.net.Uri.decode(loc.substring(loc.lastIndexOf("/releases/tag/") + 14));
        String apk = "https://github.com/" + repo + "/releases/download/" + tag + "/MiniEncanto.apk";
        HttpURLConnection h = (HttpURLConnection) new URL(apk).openConnection();
        h.setRequestMethod("HEAD"); h.setInstanceFollowRedirects(false); h.setConnectTimeout(15000); h.setReadTimeout(15000);
        int code = h.getResponseCode(); h.disconnect();
        return new String[]{tag, (code == 200 || (code >= 300 && code < 400)) ? apk : ""};
    }
    static int[] partes(String v) {
        String[] a = v.replaceAll("^[vV]", "").split("\\.");
        int[] r = new int[3];
        for (int i = 0; i < 3 && i < a.length; i++) { try { r[i] = Integer.parseInt(a[i].replaceAll("[^0-9]", "")); } catch (Exception ignored) { } }
        return r;
    }
    static boolean esMayor(String a, String b) {
        int[] x = partes(a), y = partes(b);
        for (int i = 0; i < 3; i++) if (x[i] != y[i]) return x[i] > y[i];
        return false;
    }
    static void revisarVersion(Context c) {
        try {
            SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String[] u = ultimaVersion(BuildConfig.REPO);
            if (u[1].isEmpty() || !esMayor(u[0], BuildConfig.VERSION_NAME)) return;
            if (u[0].equals(p.getString("verAvisada", ""))) return;   // un solo aviso por versión
            p.edit().putString("verAvisada", u[0]).apply();
            Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("actualizar", true);
            PendingIntent pi = PendingIntent.getActivity(c, 1, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            canal(c);
            if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
            NotificationCompat.Builder b = new NotificationCompat.Builder(c, CANAL)
                    .setSmallIcon(R.drawable.ic_notif).setColor(0xFF1646AA)
                    .setContentTitle("Hay una versión nueva de Mini Encanto (" + u[0].replaceAll("^[vV]", "") + ")")
                    .setContentText("Tocá para actualizar. Tus datos no se tocan.")
                    .setAutoCancel(true).setContentIntent(pi);
            NotificationManagerCompat.from(c).notify(99001, b.build());
        } catch (Exception ignored) { }
    }

    static boolean quiere(JSONObject e, JSONObject pref) {
        String col = e.optString("col");
        if (col.equals("aviso")) return pref.optBoolean("avisos", true);
        if (!pref.optBoolean("on", true)) return false;
        return pref.optBoolean(col, true);
    }

    static boolean empiezaConNumero(String s) { return s.length() > 0 && Character.isDigit(s.charAt(0)); }

    // Con la app cerrada: cada ~15 minutos mira si hay cambios nuevos de otros dispositivos
    public static class Revisar extends Worker {
        public Revisar(@NonNull Context c, @NonNull WorkerParameters p) { super(c, p); }
        @NonNull @Override
        public Result doWork() {
            Context c = getApplicationContext();
            SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            revisarVersion(c);
            try {
                JSONObject info = new JSONObject(p.getString("info", "{}"));
                JSONObject cr = info.optJSONObject("creds");
                if (cr == null) return Result.success();
                JSONObject pref = info.optJSONObject("notif");
                if (pref == null) pref = new JSONObject();
                String api = info.optString("api", "https://api.github.com");
                String me = info.optString("dev");
                HttpURLConnection h = (HttpURLConnection) new URL(api + "/repos/" + cr.getString("owner") + "/" + cr.getString("repo") + "/contents/data.json").openConnection();
                h.setRequestProperty("Authorization", "Bearer " + cr.getString("token"));
                h.setRequestProperty("Accept", "application/vnd.github.raw");
                h.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
                h.setConnectTimeout(20000); h.setReadTimeout(40000);
                if (h.getResponseCode() != 200) return Result.success();
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                try (InputStream in = h.getInputStream()) { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) bo.write(b, 0, n); }
                JSONArray log = new JSONObject(bo.toString("UTF-8")).optJSONArray("historial");
                if (log == null) return Result.success();
                double seen = visto(c), max = seen;
                List<JSONObject> nuevos = new ArrayList<>();
                for (int i = 0; i < log.length(); i++) {
                    JSONObject e = log.getJSONObject(i);
                    double t = e.optDouble("t", 0);
                    if (t > max) max = t;
                    if (t <= seen || me.equals(e.optString("dev"))) continue;
                    if (quiere(e, pref)) nuevos.add(0, e);
                }
                p.edit().putLong("seen", Double.doubleToLongBits(max)).apply();
                if (seen <= 0) return Result.success();   // primera vez: no avisa lo viejo
                // juntar: misma persona + mismo tipo + misma acción → un solo aviso
                Map<String, List<JSONObject>> g = new LinkedHashMap<>();
                for (JSONObject e : nuevos) {
                    String k = e.optString("dev") + "|" + e.optString("col") + "|" + e.optString("accion");
                    if (!g.containsKey(k)) g.put(k, new ArrayList<>());
                    g.get(k).add(e);
                }
                for (List<JSONObject> l : g.values()) {
                    JSONObject e = l.get(0);
                    String col = e.optString("col");
                    if (col.equals("aviso")) { for (JSONObject x : l) mostrar(c, x.optString("nombre", "Mini Encanto"), x.optString("detalle")); continue; }
                    int count = 0;
                    StringBuilder names = new StringBuilder();
                    for (JSONObject x : l) {
                        String nm = x.optString("nombre");
                        int n = 1;
                        if (empiezaConNumero(nm)) { try { n = Integer.parseInt(nm.split(" ")[0]); } catch (Exception ignored) { } }
                        count += n;
                        String part = empiezaConNumero(nm) ? x.optString("detalle") : nm;
                        if (part.length() > 0) { if (names.length() > 0) names.append(", "); names.append(part); }
                    }
                    String what = col.equals("productos") ? (count == 1 ? "el producto" : "productos") : col.equals("calculadoras") ? (count == 1 ? "la calculadora" : "calculadoras") : (count == 1 ? "el mayorista" : "mayoristas");
                    String nm0 = e.optString("nombre");
                    String title = e.optString("quien") + " " + e.optString("accion") + " " + (count == 1 && !empiezaConNumero(nm0) ? what : count + " " + what);
                    String body = count == 1 && e.optString("detalle").length() > 0 ? nm0 + " · " + e.optString("detalle") : names.toString();
                    if (body.length() > 240) body = body.substring(0, 240) + "…";
                    mostrar(c, title, body);
                }
            } catch (Exception ignored) { }
            return Result.success();
        }
    }
}
