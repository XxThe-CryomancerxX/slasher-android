package com.slasher.app.data;
import androidx.annotation.NonNull;
import androidx.room.*;
@Entity(tableName="offline_pins",indices={@Index("ownerScope")})
public final class OfflinePinRow {
 @PrimaryKey @NonNull public String id="";
 @NonNull public String ownerScope="",collectionId="";
 public boolean pinned;
 public long generation,updatedAt;
}
