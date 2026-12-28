package app.relay.calls.infrastructure.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CallMapper {

  boolean validDevice(
      @Param("handle") String handle,
      @Param("token") String token,
      @Param("cutoff") long cutoff,
      @Param("now") long now);
}
