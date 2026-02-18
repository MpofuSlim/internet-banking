package zw.co.innbucks.online.banking.config;

import com.hazelcast.config.ClasspathYamlConfig;
import com.hazelcast.config.Config;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.metrics.cache.CacheMetricsRegistrar;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

@Configuration
@EnableCaching
public class CacheConfig {

	@Bean
	public Config hazelCastConfig() {

		var config = new ClasspathYamlConfig("hazelcast.yaml");
		config.setClassLoader(Thread.currentThread().getContextClassLoader());
		return config;
	}

	@Component
	@RequiredArgsConstructor
	public static class CustomCacheMetricsRegistrar {

		private final CacheMetricsRegistrar cacheMetricsRegistrar;
		private final CacheManager          cacheManager;
		private final Config                cacheConfig;

		@PostConstruct
		public void register() {

			this.cacheConfig.getMapConfigs().keySet().forEach(
					cacheName -> this.cacheMetricsRegistrar.bindCacheToRegistry(
							this.cacheManager.getCache(cacheName))
			);
		}
	}
}
