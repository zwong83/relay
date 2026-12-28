package app.relay.operations.infrastructure.mapper;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface OperationsMapper {

  List<Map<String, Object>> activation(@Param("start") long start, @Param("end") long end);

  List<Map<String, Object>> replies(@Param("start") long start, @Param("end") long end);

  long overdue(@Param("now") long now);
}
