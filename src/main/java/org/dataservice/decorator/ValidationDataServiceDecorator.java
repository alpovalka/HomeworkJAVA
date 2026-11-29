package org.dataservice.decorator;

import org.dataservice.api.DataService;

import java.util.Objects;
import java.util.Optional;

public final class ValidationDataServiceDecorator extends DataServiceDecorator {
  public ValidationDataServiceDecorator(DataService delegate) {
    super(delegate);
  }

  @Override
  public Optional<String> findDataByKey(String key) {
    requireNonBlank(key, "ключ");
    return delegate.findDataByKey(key);
  }

  @Override
  public void saveData(String key, String data) {
    requireNonBlank(key, "ключ");
    requireNonBlank(data, "значение");

    if (data.length() > 1000) {
      throw new IllegalArgumentException("Значение не должно превышать 1000 символов");
    }

    delegate.saveData(key, data);
  }

  @Override
  public boolean deleteData(String key) {
    requireNonBlank(key, "ключ");
    return delegate.deleteData(key);
  }

  private static void requireNonBlank(String value, String argumentName) {
    Objects.requireNonNull(value, argumentName);

    if (value.isBlank()) {
      throw new IllegalArgumentException("Пустой аргумент: " + argumentName);
    }
  }
}