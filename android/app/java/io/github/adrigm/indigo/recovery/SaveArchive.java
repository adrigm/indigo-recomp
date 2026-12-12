// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.recovery;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.*;

/** Data-only backup format shared with tools/anil-saves.ps1. Never deserializes Ruby. */
final class SaveArchive {
    static final String SCHEMA = "indigo.anil-saves.v1";
    static final String MANIFEST = "indigo-save-backup.json";
    /** The Spanish edition's saves; each edition writes its own folder into its copies. */
    static final String PROFILE = "indigo-anil";
    static final String TARGET = target(PROFILE);
    static final long MAX_FILE = 128L * 1024 * 1024;
    static final long MAX_TOTAL = 512L * 1024 * 1024;
    static final long MAX_ARCHIVE = MAX_TOTAL + 2L * 1024 * 1024;
    static final long RESERVE = 16L * 1024 * 1024;
    static final int MAX_SLOTS = 10000;
    private static final Pattern SLOT = Pattern.compile("(?:Game|Partida [0-9]+|Auto [1-3]|Backup[0-9]+)\\.rxdata(?:\\.bak)?");

    static final class Slot {
        final String name, hash;
        final long size;
        Slot(String name, long size, String hash) { this.name = name; this.size = size; this.hash = hash; }
        boolean same(Slot other) { return name.equals(other.name) && size == other.size && hash.equals(other.hash); }
    }

    static boolean slotName(String name) { return SLOT.matcher(name).matches(); }

    /** Where the copies of an edition's saves go back to, relative to the app's data. */
    static String target(String profile) {
        if (!profile.matches("[a-z0-9-]{1,40}")) throw new IllegalArgumentException("Unexpected save profile.");
        return "files/saves/" + profile;
    }

    static List<Slot> inspect(File directory) throws IOException {
        List<Slot> result = new ArrayList<>();
        if (!directory.exists()) return result;
        safe(directory);
        if (!directory.isDirectory()) throw problem("La carpeta de partidas no es un directorio.");
        File[] children = directory.listFiles();
        if (children == null) throw problem("No se puede leer la carpeta de partidas.");
        Arrays.sort(children, (a, b) -> a.getName().compareTo(b.getName()));
        Set<String> seen = new HashSet<>();
        long total = 0;
        for (File file : children) {
            if (!slotName(file.getName())) continue;
            safe(file);
            if (!file.isFile()) throw problem("Un slot de partida no es un archivo normal.");
            if (!seen.add(file.getName().toLowerCase(Locale.ROOT))) throw problem("Hay slots con nombres ambiguos.");
            Slot slot;
            try (InputStream input = new FileInputStream(file)) {
                slot = digest(input, null, file.getName(), file.length());
            }
            total += slot.size;
            if (total > MAX_TOTAL || result.size() >= MAX_SLOTS) throw problem("Demasiadas partidas para una sola copia.");
            result.add(slot);
        }
        return result;
    }

    static void exportZip(File directory, File destination) throws IOException {
        exportZip(directory, destination, TARGET);
    }

    static void exportZip(File directory, File destination, String target) throws IOException {
        List<Slot> slots = inspect(directory);
        if (slots.isEmpty()) throw problem("Todavía no hay partidas guardadas de Añil.");
        if (!destination.createNewFile()) throw problem("El archivo de copia ya existe.");
        try (FileOutputStream file = new FileOutputStream(destination);
             ZipOutputStream zip = new ZipOutputStream(file)) {
            for (Slot slot : slots) {
                File source = new File(directory, slot.name);
                safe(source);
                zip.putNextEntry(new ZipEntry("saves/" + slot.name));
                try (InputStream input = new FileInputStream(source)) {
                    if (!slot.same(digest(input, zip, slot.name, slot.size))) throw problem("Una partida cambió mientras se copiaba. Cierra el juego.");
                }
                zip.closeEntry();
            }
            List<Slot> after = inspect(directory);
            if (!same(slots, after)) throw problem("Las partidas cambiaron durante la copia. Cierra el juego.");
            zip.putNextEntry(new ZipEntry(MANIFEST));
            zip.write(manifest(slots, target).getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.finish();
            zip.flush();
            file.getFD().sync();
        }
        readZip(destination, null, target);
    }

    static List<Slot> readZip(File archive, File destination) throws IOException {
        return readZip(archive, destination, TARGET);
    }

    /**
     * Destination, when present, must be a new empty directory owned by this transaction.
     * A copy of another edition's saves is refused: each edition keeps its own.
     */
    static List<Slot> readZip(File archive, File destination, String target) throws IOException {
        safe(archive);
        if (!archive.isFile() || archive.length() > MAX_ARCHIVE) throw problem("El ZIP de partidas supera el límite admitido.");
        if (destination != null) {
            safe(destination);
            String[] names = destination.list();
            if (!destination.isDirectory() || names == null || names.length != 0) throw problem("El destino temporal no está vacío.");
        }
        try (ZipFile zip = new ZipFile(archive)) {
            Map<String, ZipEntry> entries = new HashMap<>();
            Set<String> names = new HashSet<>();
            Enumeration<? extends ZipEntry> enumeration = zip.entries();
            while (enumeration.hasMoreElements()) {
                ZipEntry entry = enumeration.nextElement();
                if (entry.isDirectory() || !names.add(entry.getName().toLowerCase(Locale.ROOT)) || entries.size() > MAX_SLOTS) {
                    throw problem("El ZIP contiene rutas o entradas duplicadas no admitidas.");
                }
                entries.put(entry.getName(), entry);
            }
            ZipEntry manifest = entries.get(MANIFEST);
            if (manifest == null || manifest.getSize() < 1 || manifest.getSize() > 1024 * 1024) throw problem("Falta el manifiesto de partidas o no es válido.");
            Object value;
            try (InputStream input = zip.getInputStream(manifest)) {
                value = new Json(new String(readBytes(input, 1024 * 1024), StandardCharsets.UTF_8)).parse();
            }
            Map<?, ?> object = object(value);
            if (!SCHEMA.equals(object.get("schema")) || !target.equals(object.get("targetDirectory"))) throw problem("Esta copia no corresponde al perfil Añil admitido.");
            Object rawFiles = object.get("files");
            if (!(rawFiles instanceof List)) throw problem("El manifiesto no contiene una lista de partidas.");
            List<?> records = (List<?>) rawFiles;
            if (records.isEmpty() || records.size() > MAX_SLOTS || entries.size() != records.size() + 1) throw problem("El ZIP contiene archivos ajenos al manifiesto.");
            List<Slot> result = new ArrayList<>();
            names.clear();
            long total = 0;
            for (Object raw : records) {
                Map<?, ?> record = object(raw);
                Object rawName = record.get("name"), rawHash = record.get("sha256"), rawSize = record.get("sizeBytes");
                if (!(rawName instanceof String) || !(rawHash instanceof String) || !(rawSize instanceof Long)) throw problem("Un registro de partida no es válido.");
                String name = (String) rawName, hash = (String) rawHash;
                long size = (Long) rawSize;
                if (!slotName(name) || !names.add(name.toLowerCase(Locale.ROOT)) || !hash.matches("[a-f0-9]{64}") || !"4.8".equals(record.get("marshalHeader"))) throw problem("Nombre o checksum de partida no admitido.");
                ZipEntry entry = entries.get("saves/" + name);
                if (size < 3 || size > MAX_FILE || entry == null || entry.getSize() != size) throw problem("El tamaño de una partida no coincide con su manifiesto.");
                total += size;
                if (total > MAX_TOTAL) throw problem("La copia supera el límite total de partidas.");
                Slot actual;
                if (destination == null) {
                    try (InputStream input = zip.getInputStream(entry)) { actual = digest(input, null, name, size); }
                } else {
                    File output = new File(destination, name);
                    if (!output.createNewFile()) throw problem("Un slot temporal ya existe.");
                    try (InputStream input = zip.getInputStream(entry); FileOutputStream stream = new FileOutputStream(output)) {
                        actual = digest(input, stream, name, size);
                        stream.getFD().sync();
                    }
                }
                if (!hash.equals(actual.hash)) throw problem("El checksum de una partida no coincide. No se ha importado.");
                result.add(actual);
            }
            return result;
        }
    }

    private static Map<?, ?> object(Object value) throws IOException {
        if (!(value instanceof Map)) throw problem("Manifiesto de partidas no válido.");
        return (Map<?, ?>) value;
    }

    static long total(List<Slot> slots) { long total = 0; for (Slot slot : slots) total += slot.size; return total; }

    static boolean same(List<Slot> a, List<Slot> b) {
        if (a.size() != b.size()) return false;
        Map<String, Slot> byName = new HashMap<>();
        for (Slot slot : b) byName.put(slot.name, slot);
        for (Slot slot : a) if (!byName.containsKey(slot.name) || !slot.same(byName.get(slot.name))) return false;
        return true;
    }

    static void safe(File file) throws IOException {
        if (!file.getCanonicalFile().equals(file.getAbsoluteFile())) throw problem("No se admiten enlaces en las carpetas de partidas.");
    }

    static void space(File location, long bytes) throws IOException {
        if (bytes < 0 || location.getUsableSpace() < bytes + RESERVE) throw problem("No hay espacio suficiente para conservar y recuperar las partidas.");
    }

    static long copy(InputStream input, File destination, long limit) throws IOException {
        if (!destination.createNewFile()) throw problem("El archivo temporal ya existe.");
        long total = 0;
        byte[] buffer = new byte[65536];
        try (FileOutputStream output = new FileOutputStream(destination)) {
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > limit) throw problem("La copia supera el límite de tamaño.");
                space(destination.getParentFile(), count);
                output.write(buffer, 0, count);
            }
            output.getFD().sync();
        }
        return total;
    }

    private static Slot digest(InputStream input, OutputStream output, String name, long expected) throws IOException {
        if (expected < 3 || expected > MAX_FILE) throw problem("Una partida supera el límite de tamaño.");
        MessageDigest hash;
        try { hash = MessageDigest.getInstance("SHA-256"); } catch (NoSuchAlgorithmException e) { throw new IOException(e); }
        long count = 0;
        byte[] buffer = new byte[65536];
        int read;
        while ((read = input.read(buffer)) != -1) {
            for (int i = 0; count + i < 2 && i < read; i++) {
                int wanted = count + i == 0 ? 4 : 8;
                if ((buffer[i] & 255) != wanted) throw problem("Una partida no tiene la cabecera Marshal 4.8 admitida.");
            }
            count += read;
            if (count > expected) throw problem("Una partida excede el tamaño declarado.");
            hash.update(buffer, 0, read);
            if (output != null) output.write(buffer, 0, read);
        }
        if (count != expected) throw problem("Una partida está truncada.");
        StringBuilder text = new StringBuilder();
        for (byte b : hash.digest()) text.append(String.format(Locale.ROOT, "%02x", b & 255));
        return new Slot(name, count, text.toString());
    }

    private static byte[] readBytes(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (output.size() + read > limit) throw problem("El manifiesto es demasiado grande.");
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static String manifest(List<Slot> slots, String target) {
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        date.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder json = new StringBuilder("{\"schema\":\"").append(SCHEMA)
            .append("\",\"createdUtc\":\"").append(date.format(new Date()))
            .append("\",\"targetDirectory\":\"").append(target)
            .append("\",\"validation\":\"names-marshal-header-and-checksums-only-game-load-not-tested\",\"files\":[");
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            if (i != 0) json.append(',');
            json.append("{\"name\":\"").append(slot.name).append("\",\"sizeBytes\":").append(slot.size)
                .append(",\"sha256\":\"").append(slot.hash).append("\",\"marshalHeader\":\"4.8\"}");
        }
        return json.append("]}").toString();
    }

    static final class Problem extends IOException { Problem(String message) { super(message); } }
    static IOException problem(String message) { return new Problem(message); }

    /** Small bounded JSON reader: no extra runtime library, duplicate keys rejected. */
    private static final class Json {
        final String text;
        int position;
        Json(String text) { this.text = text; }
        Object parse() throws IOException {
            if (!text.isEmpty() && text.charAt(0) == '\ufeff') position++;
            Object result = value(0);
            whitespace();
            if (position != text.length()) throw problem("Datos extra en el manifiesto.");
            return result;
        }
        void whitespace() { while (position < text.length() && " \r\n\t".indexOf(text.charAt(position)) >= 0) position++; }
        boolean take(char c) { whitespace(); if (position < text.length() && text.charAt(position) == c) { position++; return true; } return false; }
        void expect(char c) throws IOException { if (!take(c)) throw problem("Sintaxis de manifiesto no válida."); }
        Object value(int depth) throws IOException {
            if (depth > 16) throw problem("Manifiesto demasiado anidado.");
            whitespace();
            if (position >= text.length()) throw problem("Manifiesto truncado.");
            char c = text.charAt(position);
            if (c == '"') return string();
            if (take('{')) {
                Map<String, Object> map = new LinkedHashMap<>();
                if (take('}')) return map;
                do {
                    String key = string(); expect(':');
                    if (map.containsKey(key)) throw problem("Clave duplicada en el manifiesto.");
                    map.put(key, value(depth + 1));
                } while (take(','));
                expect('}'); return map;
            }
            if (take('[')) {
                List<Object> list = new ArrayList<>();
                if (take(']')) return list;
                do { list.add(value(depth + 1)); if (list.size() > MAX_SLOTS) throw problem("Lista demasiado grande."); } while (take(','));
                expect(']'); return list;
            }
            for (String literal : new String[]{"true", "false", "null"}) {
                if (text.startsWith(literal, position)) { position += literal.length(); return literal.equals("null") ? null : Boolean.valueOf(literal); }
            }
            int start = position;
            if (c == '-') position++;
            while (position < text.length() && text.charAt(position) >= '0' && text.charAt(position) <= '9') position++;
            String number = text.substring(start, position);
            if (!number.matches("-?(?:0|[1-9][0-9]*)")) throw problem("Número no válido en el manifiesto.");
            try { return Long.valueOf(number); } catch (NumberFormatException e) { throw problem("Número fuera de límites."); }
        }
        String string() throws IOException {
            expect('"');
            StringBuilder output = new StringBuilder();
            while (position < text.length()) {
                char c = text.charAt(position++);
                if (c == '"') return output.toString();
                if (c < 32) throw problem("Texto no válido en el manifiesto.");
                if (c == '\\') {
                    if (position >= text.length()) break;
                    c = text.charAt(position++);
                    switch (c) {
                        case '"': case '\\': case '/': break;
                        case 'b': c = '\b'; break; case 'f': c = '\f'; break;
                        case 'n': c = '\n'; break; case 'r': c = '\r'; break; case 't': c = '\t'; break;
                        case 'u':
                            if (position + 4 > text.length()) throw problem("Escape truncado en el manifiesto.");
                            try { c = (char) Integer.parseInt(text.substring(position, position + 4), 16); }
                            catch (NumberFormatException e) { throw problem("Escape no válido."); }
                            position += 4; break;
                        default: throw problem("Escape no válido en el manifiesto.");
                    }
                }
                output.append(c);
            }
            throw problem("Texto truncado en el manifiesto.");
        }
    }
}
