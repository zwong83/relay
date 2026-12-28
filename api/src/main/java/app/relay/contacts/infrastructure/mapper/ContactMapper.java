package app.relay.contacts.infrastructure.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ContactMapper {

  boolean hasBlock(@Param("holder") String holder, @Param("peer") String peer);

  List<Map<String, Object>> profile(@Param("handle") String handle);

  List<Map<String, Object>> findLink(@Param("first") String first, @Param("second") String second);

  int connectionCount(@Param("handle") String handle);

  boolean hasLink(@Param("first") String first, @Param("second") String second);

  int createLink(@Param("first") String first, @Param("second") String second);

  List<Map<String, Object>> lockLink(@Param("first") String first, @Param("second") String second);

  int block(@Param("holder") String holder, @Param("peer") String peer);

  int unblock(@Param("holder") String holder, @Param("peer") String peer);

  int changeState(
      @Param("state") String state,
      @Param("actor") String actor,
      @Param("changed") long changed,
      @Param("first") String first,
      @Param("second") String second);

  int removeInvitations(@Param("first") String first, @Param("second") String second);
}
