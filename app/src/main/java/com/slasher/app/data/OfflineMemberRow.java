package com.slasher.app.data;
import androidx.annotation.NonNull;
import androidx.room.*;
@Entity(tableName="offline_members",primaryKeys={"pinId","trackKey"},indices={@Index("trackKey"),@Index("jobId")})
public final class OfflineMemberRow {
 @NonNull public String pinId="",trackKey="",jobId="",error="";
 public long rank,generation,durationMs;
}
