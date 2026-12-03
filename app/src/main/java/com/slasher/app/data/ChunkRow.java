// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName="download_chunks", indices={@Index("jobId")})
public final class ChunkRow {
    @PrimaryKey
    @NonNull public String id = "";
    @NonNull public String jobId = "";
    @NonNull public String checksum = "";
    @NonNull public String payload = "";
    @ColumnInfo(defaultValue="0") public long startByte;
    @ColumnInfo(defaultValue="0") public long endByte;
    @ColumnInfo(defaultValue="0") public long durableBytes;
}
