package app.relay.identity.infrastructure.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ProofMapper {

  int clearProofs(
      @Param("email") String email,
      @Param("purpose") String purpose,
      @Param("holder") String holder);

  int insertProof(
      @Param("token") String token,
      @Param("purpose") String purpose,
      @Param("email") String email,
      @Param("holder") String holder,
      @Param("expires") long expires);

  int consumeProof(
      @Param("token") String token,
      @Param("purpose") String purpose,
      @Param("email") String email,
      @Param("holder") String holder,
      @Param("now") long now);
}
