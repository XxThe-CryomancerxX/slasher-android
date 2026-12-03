// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName="members", indices={@Index("collectionId"),@Index("trackKey")})
public final class MemberRow {
    @PrimaryKey
    @NonNull public String id = "";
    @NonNull public String collectionId = "";
    @NonNull public String trackKey = "";
    @NonNull public String anchorId = "";
    @NonNull public String payload = "";
    @ColumnInfo(defaultValue="0") public long rank;
    @ColumnInfo(defaultValue="0") public long logicalCounter;
    @ColumnInfo(defaultValue="0") public boolean deleted;
}
