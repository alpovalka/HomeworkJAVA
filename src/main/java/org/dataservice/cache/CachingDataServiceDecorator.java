package org.dataservice.cache;

import org.dataservice.api.DataService;
import org.dataservice.decorator.DataServiceDecorator;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class CachingDataServiceDecorator extends DataServiceDecorator {
  private final CachePolicy cachePolicy;
  private final Map<String, Optional<String>> cache = new HashMap<>();

  public CachingDataServiceDecorator(DataService delegate, CachePolicy cachePolicy) {
    super(delegate);
    this.cachePolicy = Objects.requireNonNull(cachePolicy, "cachePolicy");
  }

  @Override
  public Optional<String> findDataByKey(String key) {
    Optional<String> cachedResult = cache.get(key);
    if (cachedResult != null) {
      return cachedResult;
    }

    Optional<String> result = Objects.requireNonNull(
      delegate.findDataByKey(key), "delegate returned null"
    );

    if (cachePolicy.shouldCache(key, result)) {
      cache.put(key, result);
    }

    return result;
  }

  @Override
  public void saveData(String key, String data) {
    delegate.saveData(key, data);
    cache.put(key, Optional.of(data));
  }

  @Override
  public boolean deleteData(String key) {
    boolean deleted = delegate.deleteData(key);
    cache.remove(key);
    return deleted;
  }
}