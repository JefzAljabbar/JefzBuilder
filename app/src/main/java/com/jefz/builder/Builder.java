package com.jefz.builder;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import com.android.apksig.ApkSigner;
import com.android.tools.r8.D8;
import com.android.tools.r8.D8Command;
import com.android.tools.r8.OutputMode;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

class Builder {
    interface Log { void add(String s); default void step(String s) {} }
    final Context c; final Log log;
    Builder(Context c, Log log) { this.c = c; this.log = log; }

    File build(InputStream zip) throws Exception {
        File work = new File(c.getCacheDir(), "work"), src = new File(work, "src");
        delete(work); src.mkdirs();

        log.add("[1/6] Ekstrak ZIP...");
        unzip(zip, src);
        File manifest = findManifest(src);
        if (manifest == null) throw new Exception("AndroidManifest.xml tidak ditemukan");
        File main = manifest.getParentFile();
        boolean std = main.getName().equals("main") && main.getParentFile().getName().equals("src");
        File module = std ? main.getParentFile().getParentFile() : main;
        File gf = new File(module, "build.gradle");
        if (!gf.exists()) gf = new File(module, "build.gradle.kts");
        String gradle = gf.exists() ? read(gf) : "";

        String xml = read(manifest);
        String ns = find(gradle, "(?m)^\\s*namespace\\s*=?\\s*[\"']([^\"']+)", find(xml, "\\spackage\\s*=\\s*\"([^\"]+)\"", null));
        String appId = find(gradle, "(?m)^\\s*applicationId\\s*=?\\s*[\"']([^\"']+)", ns);
        if (ns == null) ns = appId;
        if (ns == null) throw new Exception("package / namespace tidak ditemukan");
        String min = find(gradle, "minSdk(?:Version)?\\s*[=(]?\\s*(\\d+)", "21");
        String target = find(gradle, "targetSdk(?:Version)?\\s*[=(]?\\s*(\\d+)", "34");
        String vc = find(gradle, "versionCode\\s*[=(]?\\s*(\\d+)", "1");
        String vn = find(gradle, "versionName\\s*[=(]?\\s*[\"']([^\"']+)", "1.0");
        log.add("Package: " + appId + " (min " + min + ", target " + target + ")");
        if (Pattern.compile("(?m)^\\s*(implementation|api)\\b(?!.*(fileTree|files\\())").matcher(gradle).find())
            log.add("PERINGATAN: ada dependency Maven, tidak didukung offline (pakai libs/*.jar)");

        xml = xml.replace("${applicationId}", appId);
        if (xml.matches("(?s).*\\spackage\\s*=\\s*\"[^\"]*\".*"))
            xml = xml.replaceFirst("(\\s)package\\s*=\\s*\"[^\"]*\"", "$1package=\"" + ns + "\"");
        else xml = xml.replaceFirst("<manifest", "<manifest package=\"" + ns + "\"");
        File mf = new File(work, "AndroidManifest.xml");
        write(mf, xml);

        File javaDir = new File(main, "java");
        if (!javaDir.isDirectory()) javaDir = new File(main, "src");
        List<File> javas = new ArrayList<>(), kts = new ArrayList<>(), jars = new ArrayList<>();
        walk(javaDir, ".java", javas); walk(javaDir, ".kt", kts); walk(new File(main, "kotlin"), ".kt", kts);
        if (!kts.isEmpty()) throw new Exception("Proyek Kotlin belum didukung, hanya Java");
        walk(new File(module, "libs"), ".jar", jars);

        File android = asset("android.jar"), stubs = asset("core-lambda-stubs.jar");

        log.add("[2/6] Compile resource (aapt2)...");
        File res = new File(main, "res"), compiled = new File(work, "res.zip"), base = new File(work, "base.apk");
        File gen = new File(work, "gen"); gen.mkdirs();
        if (res.isDirectory()) aapt2("compile", "--dir", res.getPath(), "-o", compiled.getPath());
        log.add("[3/6] Link resource...");
        List<String> a = new ArrayList<>(Arrays.asList("link", "-o", base.getPath(), "-I", android.getPath(),
                "--manifest", mf.getPath(), "--java", gen.getPath(), "--auto-add-overlay",
                "--min-sdk-version", min, "--target-sdk-version", target, "--version-code", vc, "--version-name", vn));
        if (!appId.equals(ns)) Collections.addAll(a, "--rename-manifest-package", appId);
        File assets = new File(main, "assets");
        if (assets.isDirectory()) Collections.addAll(a, "-A", assets.getPath());
        if (compiled.exists()) a.add(compiled.getPath());
        aapt2(a.toArray(new String[0]));

        log.add("[4/6] Compile Java (ECJ)...");
        File bc = new File(gen, ns.replace('.', '/') + "/BuildConfig.java");
        if (!new File(javaDir, ns.replace('.', '/') + "/BuildConfig.java").exists()) {
            bc.getParentFile().mkdirs();
            write(bc, "package " + ns + ";\npublic final class BuildConfig {\n public static final boolean DEBUG=true;\n"
                    + " public static final String APPLICATION_ID=\"" + appId + "\";\n public static final String BUILD_TYPE=\"debug\";\n"
                    + " public static final int VERSION_CODE=" + vc + ";\n public static final String VERSION_NAME=\"" + vn + "\";\n}\n");
        }
        walk(gen, ".java", javas);
        File classes = new File(work, "classes"); classes.mkdirs();
        StringBuilder cp = new StringBuilder(classes.getPath());
        for (File j : jars) cp.append(':').append(j.getPath());
        List<String> e = new ArrayList<>(Arrays.asList("-1.8", "-proc:none", "-nowarn", "-encoding", "UTF-8",
                "-bootclasspath", android.getPath() + ":" + stubs.getPath(), "-classpath", cp.toString(), "-d", classes.getPath()));
        for (File f : javas) e.add(f.getPath());
        StringWriter err = new StringWriter();
        PrintWriter pw = new PrintWriter(err);
        boolean ok = new org.eclipse.jdt.internal.compiler.batch.Main(pw, pw, false, null, null).compile(e.toArray(new String[0]));
        pw.flush();
        if (!ok) throw new Exception("Error Java:\n" + err.toString().replace(src.getPath() + "/", ""));

        log.add("[5/6] Dex (D8)...");
        File dex = new File(work, "dex"); dex.mkdirs();
        List<File> cls = new ArrayList<>();
        walk(classes, ".class", cls);
        D8Command.Builder d = D8Command.builder().addLibraryFiles(android.toPath(), stubs.toPath())
                .setMinApiLevel(Integer.parseInt(min)).setOutput(dex.toPath(), OutputMode.DexIndexed);
        for (File f : cls) d.addProgramFiles(f.toPath());
        for (File j : jars) d.addProgramFiles(j.toPath());
        D8.run(d.build());

        log.add("[6/6] Packaging & sign...");
        File unsigned = new File(work, "unsigned.apk");
        pack(base, unsigned, dex, new File(main, "jniLibs"));
        File outDir = new File(c.getFilesDir(), "out");
        delete(outDir); outDir.mkdirs();
        File out = new File(outDir, appId + ".apk");
        sign(unsigned, out, Integer.parseInt(min));
        delete(work);
        return out;
    }

    // null = bisa offline, selain itu alasan harus online
    static String needsCloud(Context c, File zip) throws IOException {
        File dir = new File(c.getCacheDir(), "detect");
        delete(dir); dir.mkdirs();
        try (InputStream in = new FileInputStream(zip)) { unzip(in, dir); }
        try {
            List<File> all = new ArrayList<>();
            walk(dir, "", all);
            all.removeIf(f -> f.getPath().contains("/build/") || f.getPath().contains("__MACOSX"));
            int manifests = 0;
            for (File f : all) {
                String n = f.getName();
                if (n.endsWith(".kt")) return "Kotlin";
                if (n.equals("CMakeLists.txt") || n.equals("Android.mk")) return "kode C/C++";
                if (f.getPath().endsWith("src/main/AndroidManifest.xml")) manifests++;
                if (!n.equals("build.gradle") && !n.equals("build.gradle.kts")) continue;
                String g = read(f);
                if (Pattern.compile("(?m)^\\s*(implementation|api|kapt|ksp|annotationProcessor|compileOnly)\\b(?!.*(fileTree|files\\())").matcher(g).find()) return "dependency Maven";
                if (Pattern.compile("externalNativeBuild|buildConfigField|resValue|manifestPlaceholders|productFlavors|buildFeatures").matcher(g).find()) return "konfigurasi Gradle khusus";
            }
            if (manifests > 1) return "multi-modul";
            return findManifest(dir) == null ? "struktur tidak dikenal" : null;
        } finally { delete(dir); }
    }

    void aapt2(String... args) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(c.getApplicationInfo().nativeLibraryDir + "/libaapt2.so");
        Collections.addAll(cmd, args);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        copy(p.getInputStream(), o);
        if (p.waitFor() != 0) throw new Exception("aapt2:\n" + o.toString("UTF-8"));
    }

    void pack(File base, File out, File dex, File jni) throws Exception {
        try (ZipFile in = new ZipFile(base); ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
            for (ZipEntry e : Collections.list(in.entries())) {
                ZipEntry n = new ZipEntry(e.getName());
                if (e.getMethod() == ZipEntry.STORED) { n.setMethod(ZipEntry.STORED); n.setSize(e.getSize()); n.setCrc(e.getCrc()); }
                z.putNextEntry(n);
                try (InputStream is = in.getInputStream(e)) { copy(is, z); }
                z.closeEntry();
            }
            List<File> files = new ArrayList<>();
            walk(dex, ".dex", files);
            for (File f : files) put(z, f.getName(), f);
            files.clear();
            walk(jni, ".so", files);
            for (File f : files) put(z, "lib/" + f.getParentFile().getName() + "/" + f.getName(), f);
        }
    }

    static void put(ZipOutputStream z, String name, File f) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        try (InputStream in = new FileInputStream(f)) { copy(in, z); }
        z.closeEntry();
    }

    // kunci dibuat sekali & disimpan di AndroidKeyStore
    void sign(File in, File out, int min) throws Exception {
        String alias = "jefzbuilder";
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(alias)) {
            KeyPairGenerator g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore");
            g.initialize(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_SHA1, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).build());
            g.generateKeyPair();
        }
        ApkSigner.SignerConfig s = new ApkSigner.SignerConfig.Builder("CERT", (PrivateKey) ks.getKey(alias, null),
                Collections.singletonList((X509Certificate) ks.getCertificate(alias))).build();
        new ApkSigner.Builder(Collections.singletonList(s)).setInputApk(in).setOutputApk(out)
                .setMinSdkVersion(min).setV1SigningEnabled(true).setV2SigningEnabled(true).build().sign();
    }

    File asset(String name) throws IOException {
        File f = new File(c.getFilesDir(), name);
        try (InputStream in = c.getAssets().open(name); OutputStream o = new FileOutputStream(f)) { copy(in, o); }
        return f;
    }

    static void unzip(InputStream in, File dir) throws IOException {
        String root = dir.getCanonicalPath() + "/";
        try (ZipInputStream z = new ZipInputStream(in)) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                File f = new File(dir, e.getName());
                if (!f.getCanonicalPath().startsWith(root)) continue; // cegah zip slip
                if (e.isDirectory()) { f.mkdirs(); continue; }
                f.getParentFile().mkdirs();
                try (OutputStream o = new FileOutputStream(f)) { copy(z, o); }
            }
        }
    }

    // cari manifest paling dangkal, utamakan src/main
    static File findManifest(File dir) {
        List<File> all = new ArrayList<>();
        walk(dir, "AndroidManifest.xml", all);
        all.removeIf(f -> f.getPath().contains("/build/") || f.getPath().contains("__MACOSX"));
        all.sort(Comparator.<File>comparingInt(f -> f.getPath().endsWith("src/main/AndroidManifest.xml") ? 0 : 1)
                .thenComparingInt(f -> f.getPath().length()));
        return all.isEmpty() ? null : all.get(0);
    }

    static void walk(File d, String ext, List<File> out) {
        File[] l = d.listFiles();
        if (l == null) return;
        for (File f : l) if (f.isDirectory()) walk(f, ext, out); else if (f.getName().endsWith(ext)) out.add(f);
    }

    static void delete(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File x : l) delete(x);
        f.delete();
    }

    static String find(String s, String regex, String def) {
        Matcher m = Pattern.compile(regex).matcher(s);
        return m.find() ? m.group(1) : def;
    }

    static String read(File f) throws IOException { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }
    static void write(File f, String s) throws IOException { Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8)); }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[65536];
        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
    }
}
