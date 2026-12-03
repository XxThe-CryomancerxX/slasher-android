// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName="download_jobs", indices={@Index("ownerScope"),@Index("state"),@Index("trackKey")})
public final class DownloadRow {
    @PrimaryKey
    @NonNull public String id = "";
    @NonNull public String ownerScope = "";
    @NonNull public String trackKey = "";
    @NonNull public String state = "";
    @NonNull public String attemptId = "";
    @NonNull public String payload = "";
    @ColumnInfo(defaultValue="0") public long updatedAt;
    @ColumnInfo(defaultValue="0") public long createdAt;
}
