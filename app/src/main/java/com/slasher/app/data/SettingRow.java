// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app.data;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName="settings")
public final class SettingRow {
    @PrimaryKey
    @NonNull public String key = "";
    @NonNull public String value = "";
}
