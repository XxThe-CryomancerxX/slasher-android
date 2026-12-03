// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName="media_files", indices={@Index("trackKey"),@Index("uri"),@Index("sha256")})
public final class MediaFileRow {
    @PrimaryKey
    @NonNull public String id = "";
    @NonNull public String trackKey = "";
    @NonNull public String uri = "";
    @NonNull public String sha256 = "";
    @NonNull public String payload = "";
    @ColumnInfo(defaultValue="0") public long bytes;
    @ColumnInfo(defaultValue="0") public long verifiedAt;
    @ColumnInfo(defaultValue="0") public boolean availableOffline;
    @ColumnInfo(defaultValue="0") public boolean owned;
}
