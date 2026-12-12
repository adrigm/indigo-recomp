// SPDX-License-Identifier: GPL-3.0-only
package io.github.adrigm.indigo.app;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import io.github.adrigm.indigo.display.Lang;
import io.github.adrigm.indigo.setup.AnilBundles;
import io.github.adrigm.indigo.setup.AnilPreparation;

import java.io.IOException;
import java.io.InputStream;

/** A folder chosen with the system picker, read through the Storage Access Framework. */
final class SafTreeSource implements AnilPreparation.Source {
    private static final String[] COLUMNS = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE};

    private final ContentResolver resolver;
    private final Uri tree;

    SafTreeSource(ContentResolver resolver, Uri tree) {
        this.resolver = resolver;
        this.tree = tree;
    }

    @Override
    public void forEach(AnilPreparation.EntryConsumer consumer)
            throws IOException, AnilBundles.PreparationException {
        walk(DocumentsContract.getTreeDocumentId(tree), "", consumer, 0);
    }

    private void walk(String documentId, String prefix, AnilPreparation.EntryConsumer consumer, int depth)
            throws IOException, AnilBundles.PreparationException {
        if (depth > 12) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId);
        try (Cursor cursor = resolver.query(children, COLUMNS, null, null, null)) {
            if (cursor == null) throw new IOException(Lang.t("No se puede leer la carpeta elegida.",
                    "Cannot read the chosen folder."));
            while (cursor.moveToNext()) {
                String id = cursor.getString(0);
                String name = cursor.getString(1);
                String mime = cursor.getString(2);
                long size = cursor.isNull(3) ? -1 : cursor.getLong(3);
                if (name == null || name.isEmpty() || name.contains("/")) continue;
                String path = prefix + name;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    walk(id, path + "/", consumer, depth + 1);
                } else {
                    Uri document = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    consumer.accept(new AnilPreparation.Entry() {
                        public String path() { return path; }
                        public long size() { return size; }
                        public InputStream open() throws IOException {
                            InputStream in = resolver.openInputStream(document);
                            if (in == null) throw new IOException(Lang.t("No se puede abrir ", "Cannot open ") + path);
                            return in;
                        }
                    });
                }
            }
        }
    }
}
