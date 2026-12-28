package app.relay;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.classreading.CachingMetadataReaderFactory;
import org.springframework.web.bind.annotation.RestController;

class ArchitectureTest {
  private final PathMatchingResourcePatternResolver resources =
      new PathMatchingResourcePatternResolver();

  private Set<Class<?>> featureClasses() throws IOException, ClassNotFoundException {
    var reader = new CachingMetadataReaderFactory(resources);
    var classes = new HashSet<Class<?>>();
    for (var resource : resources.getResources("classpath*:app/relay/*/**/*.class")) {
      var name = reader.getMetadataReader(resource).getClassMetadata().getClassName();
      classes.add(Class.forName(name, false, getClass().getClassLoader()));
    }
    assertFalse(classes.isEmpty());
    return classes;
  }

  @Test
  void controllersAndServicesDoNotBypassRepositoryBoundaries() throws Exception {
    for (var type : featureClasses()) {
      boolean controller = type.isAnnotationPresent(RestController.class);
      if (!controller && !type.getPackageName().contains(".application.")) continue;
      for (var constructor : type.getDeclaredConstructors()) {
        for (var dependency : constructor.getParameterTypes()) {
          String name = dependency.getName();
          String edge = type.getName() + " -> " + name;
          assertFalse(name.contains(".infrastructure.") || name.contains(".controller."), edge);
          assertFalse(name.startsWith("org.apache.ibatis.") || name.contains(".jdbc."), edge);
          if (controller) {
            assertTrue(dependency.isInterface() && name.contains(".application.service."), edge);
          } else if (name.contains(".domain.repository.")) {
            assertTrue(dependency.isInterface(), edge);
            assertEquals(
                type.getPackageName().split("\\.")[2],
                dependency.getPackageName().split("\\.")[2],
                edge);
          }
        }
      }
    }
  }

  @Test
  void eachMapperHasMatchingStatementsInItsFeatureXml() throws Exception {
    var configuration = new Configuration();
    var expected = new HashSet<String>();
    for (var mapper : featureClasses()) {
      if (!mapper.isAnnotationPresent(Mapper.class)) continue;
      var feature = mapper.getPackageName().split("\\.")[2];
      var path = "mapper/" + feature + "/" + mapper.getSimpleName() + ".xml";
      try (var input = resources.getResource("classpath:" + path).getInputStream()) {
        new XMLMapperBuilder(input, configuration, path, configuration.getSqlFragments()).parse();
      }
      assertTrue(configuration.hasMapper(mapper), path);
      for (var method : mapper.getDeclaredMethods()) {
        if (!method.isDefault()) expected.add(mapper.getName() + "." + method.getName());
      }
    }
    assertFalse(expected.isEmpty());
    var actual = new HashSet<>(configuration.getMappedStatementNames());
    actual.removeIf(name -> !name.contains("."));
    assertEquals(expected, actual);
  }
}
