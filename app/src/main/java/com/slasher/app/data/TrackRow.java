// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName="tracks", indices={@Index("titleFolded"),@Index("artistFolded"),@Index("album")})
public final class TrackRow {
    @PrimaryKey
    @NonNull public String id = "";
    @NonNull public String title = "";
    @NonNull public String titleFolded = "";
    @NonNull public String artist = "";
    @NonNull public String artistFolded = "";
    @NonNull public String album = "";
    @NonNull public String payload = "";
    @ColumnInfo(defaultValue="0") public long durationMs;
    @ColumnInfo(defaultValue="0") public long addedAt;
    @ColumnInfo(defaultValue="0") public long updatedAt;
}
