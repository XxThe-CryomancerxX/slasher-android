// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName="listen_buckets", indices={@Index("writerId"),@Index("month")})
public final class ListenBucketRow {
    @PrimaryKey
    @NonNull public String id = "";
    @NonNull public String writerId = "";
    @NonNull public String month = "";
    @NonNull public String payload = "";
    @ColumnInfo(defaultValue="0") public long revision;
    @ColumnInfo(defaultValue="0") public long updatedAt;
}
