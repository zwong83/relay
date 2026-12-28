package app.relay.access.infrastructure.mapper;

import app.relay.access.model.record.SessionRecord;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AccessMapper {

  int audit(
      @Param("now") long now,
      @Param("actor") String actor,
      @Param("action") String action,
      @Param("subject") String subject,
      @Param("auth") boolean auth);

  List<SessionRecord> session(@Param("token") String token, @Param("cutoff") long cutoff);

  int touch(@Param("now") long now, @Param("token") String token);

  List<String> lockAccount(@Param("handle") String handle);

  boolean isReviewer(@Param("handle") String handle);

  int revoke(@Param("handle") String handle);

  boolean isActive(@Param("handle") String handle, @Param("now") long now);

  boolean blocked(@Param("first") String first, @Param("second") String second);

  boolean connected(@Param("first") String first, @Param("second") String second);
}
