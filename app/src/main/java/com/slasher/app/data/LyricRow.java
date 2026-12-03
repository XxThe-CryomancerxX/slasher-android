// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName="lyric_overrides", indices={@Index("trackKey")})
public final class LyricRow {
    @PrimaryKey
    @NonNull public String id = "";
    @NonNull public String trackKey = "";
    @NonNull public String payload = "";
    @ColumnInfo(defaultValue="0") public long revision;
}
