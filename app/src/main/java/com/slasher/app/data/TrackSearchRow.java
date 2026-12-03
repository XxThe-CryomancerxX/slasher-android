// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;
import androidx.annotation.NonNull;
import androidx.room.*;
@Entity(tableName="track_search")
@Fts4(tokenizer=FtsOptions.TOKENIZER_UNICODE61)
public final class TrackSearchRow {
    @PrimaryKey(autoGenerate=true) @ColumnInfo(name="rowid") public long rowId;
    @NonNull public String trackId="";
    @NonNull public String title="";
    @NonNull public String artist="";
    @NonNull public String album="";
}
