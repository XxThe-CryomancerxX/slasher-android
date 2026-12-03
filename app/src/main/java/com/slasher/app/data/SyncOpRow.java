// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName="sync_ops", indices={@Index("epoch"),@Index("writerId"),@Index("status")})
public final class SyncOpRow {
    @PrimaryKey
    @NonNull public String id = "";
    @NonNull public String epoch = "";
    @NonNull public String writerId = "";
    @NonNull public String entityType = "";
    @NonNull public String entityId = "";
    @NonNull public String kind = "";
    @NonNull public String payload = "";
    @NonNull public String status = "";
    @ColumnInfo(defaultValue="0") public long sequence;
    @ColumnInfo(defaultValue="0") public long logicalCounter;
}
