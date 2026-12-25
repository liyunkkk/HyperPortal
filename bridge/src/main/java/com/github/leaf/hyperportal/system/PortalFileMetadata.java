// SPDX-License-Identifier: GPL-3.0-or-later
package com.github.leaf.hyperportal.system;

import java.util.LinkedHashSet;

/** File-query compatibility shared by staged payloads and persistent dock files. */
public final class PortalFileMetadata {
    private static final String DATA = "_data";
    private static final String DISPLAY_NAME = "_display_name";
    private static final String SIZE = "_size";

    public final String[] columns;
    public final Object[] values;

    private PortalFileMetadata(String[] columns, Object[] values) {
        this.columns = columns;
        this.values = values;
    }

    public static PortalFileMetadata forQuery(String uri, String displayName, long size,
            String[] projection) {
        // WeChat queries every column, then passes _data through its content-aware
        // VFS. It needs the URI itself, never our unreadable private filesystem path.
        // Weibo explicitly requests {_data} and treats it as a literal path; omit
        // that column so it falls back to reading the URI with ContentResolver.
        // See docs/OPPO_拖拽未适配窗口_应用分享回退机制.md section 6.6.
        String[] columns;
        if (projection == null || projection.length == 0) {
            columns = new String[]{DATA, DISPLAY_NAME, SIZE};
        } else {
            LinkedHashSet<String> wanted = new LinkedHashSet<>();
            for (String column : projection) {
                if (column != null && !DATA.equals(column)) wanted.add(column);
            }
            wanted.add(DISPLAY_NAME);
            columns = wanted.toArray(new String[0]);
        }

        Object[] values = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            switch (columns[i]) {
                case DATA: values[i] = uri; break;
                case DISPLAY_NAME: values[i] = displayName; break;
                case SIZE: values[i] = size; break;
                default: values[i] = null;
            }
        }
        return new PortalFileMetadata(columns, values);
    }
}
