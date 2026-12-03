// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName="collections", indices={@Index("type"),@Index("name")})
public final class CollectionRow {
    @PrimaryKey
    @NonNull public String id = "";
    @NonNull public String type = "";
    @NonNull public String name = "";
    @NonNull public String payload = "";
    @ColumnInfo(defaultValue="0") public long logicalCounter;
    @ColumnInfo(defaultValue="0") public boolean deleted;
}
