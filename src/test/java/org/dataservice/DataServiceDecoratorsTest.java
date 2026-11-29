package org.dataservice;

import org.dataservice.api.DataService;
import org.dataservice.cache.CachePolicies;
import org.dataservice.cache.CachingDataServiceDecorator;
import org.dataservice.core.InMemoryDataService;
import org.dataservice.decorator.LoggingDataServiceDecorator;
import org.dataservice.decorator.MetricsDataServiceDecorator;
import org.dataservice.decorator.ValidationDataServiceDecorator;
import org.dataservice.event.DataEvent;
import org.dataservice.event.DataOperation;
import org.dataservice.event.DataServiceListener;
import org.dataservice.event.ObservableDataServiceDecorator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DataServiceDecoratorsTest {
  @Test
  void decoratorRejectsNullDelegate() {
    assertThrows(NullPointerException.class,
      () -> new ValidationDataServiceDecorator(null));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = "   ")
  void validationRejectsInvalidArgumentsBeforeCallingDelegate(String invalid) {
    TestStorage storage = new TestStorage();
    DataService service = new ValidationDataServiceDecorator(storage);
    Class<? extends RuntimeException> expected = invalid == null
      ? NullPointerException.class
      : IllegalArgumentException.class;

    assertThrows(expected, () -> service.findDataByKey(invalid));
    assertThrows(expected, () -> service.saveData(invalid, "value"));
    assertThrows(expected, () -> service.saveData("key", invalid));
    assertThrows(expected, () -> service.deleteData(invalid));

    assertEquals(0, storage.findCalls);
    assertEquals(0, storage.saveCalls);
    assertEquals(0, storage.deleteCalls);
  }

  @Test
  void validationAccepts1000CharactersAndRejects1001() {
    TestStorage storage = new TestStorage();
    DataService service = new ValidationDataServiceDecorator(storage);
    String value = "a".repeat(1000);

    service.saveData("key", value);
    assertThrows(IllegalArgumentException.class,
      () -> service.saveData("key", "a".repeat(1001)));

    assertEquals(1, storage.saveCalls);
    assertEquals(Optional.of(value), storage.findDataByKey("key"));
  }

  @Test
  void repeatedSearchForExistingKeyUsesCache() {
    TestStorage storage = new TestStorage();
    storage.saveData("key", "value");
    DataService service = new CachingDataServiceDecorator(
      storage, CachePolicies.presentResultsOnly());

    assertEquals(Optional.of("value"), service.findDataByKey("key"));
    assertEquals(Optional.of("value"), service.findDataByKey("key"));
    assertEquals(1, storage.findCalls);
  }

  @Test
  void onlyAllResultsCachesAnEmptySearchResult() {
    TestStorage allStorage = new TestStorage();
    DataService all = new CachingDataServiceDecorator(
      allStorage, CachePolicies.allResults());

    TestStorage presentStorage = new TestStorage();
    DataService present = new CachingDataServiceDecorator(
      presentStorage, CachePolicies.presentResultsOnly());

    assertEquals(Optional.empty(), all.findDataByKey("missing"));
    assertEquals(Optional.empty(), all.findDataByKey("missing"));
    assertEquals(1, allStorage.findCalls);

    assertEquals(Optional.empty(), present.findDataByKey("missing"));
    assertEquals(Optional.empty(), present.findDataByKey("missing"));
    assertEquals(2, presentStorage.findCalls);
  }

  @Test
  void saveRefreshesCacheAndDeleteInvalidatesIt() {
    TestStorage storage = new TestStorage();
    storage.saveData("key", "old");
    DataService service = new CachingDataServiceDecorator(
      storage, CachePolicies.allResults());

    assertEquals(Optional.of("old"), service.findDataByKey("key"));

    service.saveData("key", "new");
    assertEquals(Optional.of("new"), service.findDataByKey("key"));
    assertEquals(1, storage.findCalls);

    assertTrue(service.deleteData("key"));
    assertEquals(Optional.empty(), service.findDataByKey("key"));
    assertEquals(2, storage.findCalls);
  }

  @Test
  void failedMutationsLeaveCachedValueIntact() {
    TestStorage storage = new TestStorage();
    DataService service = new CachingDataServiceDecorator(
      storage, CachePolicies.allResults());

    service.saveData("key", "old");
    storage.failure = new IllegalStateException("storage failed");

    assertThrows(IllegalStateException.class, () -> service.saveData("key", "new"));
    assertEquals(Optional.of("old"), service.findDataByKey("key"));

    assertThrows(IllegalStateException.class, () -> service.deleteData("key"));
    assertEquals(Optional.of("old"), service.findDataByKey("key"));
  }

  @Test
  void loggingUsesExactMessagesAndSkipsFailedCalls() {
    TestStorage storage = new TestStorage();
    List<String> logs = new ArrayList<>();
    DataService service = new LoggingDataServiceDecorator(storage, logs::add);

    service.saveData("key", "value");
    assertEquals(Optional.of("value"), service.findDataByKey("key"));
    assertTrue(service.deleteData("key"));

    storage.failure = new IllegalStateException("storage failed");
    assertThrows(IllegalStateException.class, () -> service.findDataByKey("key"));

    assertEquals(List.of(
      "save key=key",
      "find key=key found=true",
      "delete key=key deleted=true"
    ), logs);
  }

  @Test
  void metricsRecordsDurationEvenWhenDelegateThrows() {
    TestStorage storage = new TestStorage();
    List<String> metrics = new ArrayList<>();
    var timestamps = List.of(100L, 135L, 200L, 212L).iterator();
    DataService service = new MetricsDataServiceDecorator(
      storage, timestamps::next,
      (operation, nanos) -> metrics.add(operation + " " + nanos));

    assertEquals(Optional.empty(), service.findDataByKey("key"));

    storage.failure = new IllegalStateException("storage failed");
    assertSame(storage.failure, assertThrows(IllegalStateException.class,
      () -> service.saveData("key", "value")));

    assertEquals(List.of("find 35", "save 12"), metrics);
  }

  @Test
  void observerPublishesSaveAndSuccessfulDeleteOnly() {
    ObservableDataServiceDecorator service =
      new ObservableDataServiceDecorator(new InMemoryDataService());
    List<DataEvent> events = new ArrayList<>();
    DataServiceListener listener = events::add;

    assertTrue(service.addListener(listener));
    assertFalse(service.addListener(listener));

    service.saveData("key", "value");
    service.findDataByKey("key");
    assertFalse(service.deleteData("missing"));
    assertTrue(service.deleteData("key"));

    assertTrue(service.removeListener(listener));
    assertFalse(service.removeListener(listener));
    service.saveData("key", "another");

    assertEquals(List.of(
      new DataEvent(DataOperation.SAVED, "key", Optional.of("value")),
      new DataEvent(DataOperation.DELETED, "key", Optional.empty())
    ), events);
  }

  @Test
  void observerNotifiesInOrderUsingSnapshot() {
    ObservableDataServiceDecorator service =
      new ObservableDataServiceDecorator(new InMemoryDataService());
    List<String> calls = new ArrayList<>();
    DataServiceListener second = event -> calls.add("second " + event.key());

    service.addListener(event -> {
      calls.add("first " + event.key());
      service.removeListener(second);
    });
    service.addListener(second);

    service.saveData("one", "value");
    service.saveData("two", "value");

    assertEquals(List.of("first one", "second one", "first two"), calls);
  }

  @Test
  void fullChainValidatesLogsMeasuresNotifiesAndInvalidatesCache() {
    TestStorage storage = new TestStorage();
    List<String> logs = new ArrayList<>();
    List<String> metrics = new ArrayList<>();
    List<DataEvent> events = new ArrayList<>();
    var timestamps = List.of(0L, 5L, 10L, 15L, 20L, 25L).iterator();

    DataService cached = new CachingDataServiceDecorator(
      storage, CachePolicies.presentResultsOnly());
    ObservableDataServiceDecorator observable =
      new ObservableDataServiceDecorator(cached);
    observable.addListener(events::add);

    DataService measured = new MetricsDataServiceDecorator(
      observable, timestamps::next,
      (operation, nanos) -> metrics.add(operation + " " + nanos));
    DataService service = new ValidationDataServiceDecorator(
      new LoggingDataServiceDecorator(measured, logs::add));

    assertThrows(IllegalArgumentException.class, () -> service.saveData(" ", "value"));
    assertTrue(logs.isEmpty());
    assertTrue(metrics.isEmpty());
    assertTrue(events.isEmpty());

    service.saveData("key", "value");
    DataEvent saved = new DataEvent(DataOperation.SAVED, "key", Optional.of("value"));
    assertEquals(List.of("save key=key"), logs);
    assertEquals(List.of("save 5"), metrics);
    assertEquals(List.of(saved), events);

    assertTrue(service.deleteData("key"));
    assertEquals(Optional.empty(), service.findDataByKey("key"));
    assertEquals(1, storage.findCalls);
    assertEquals(List.of(
      saved, new DataEvent(DataOperation.DELETED, "key", Optional.empty())
    ), events);
  }

  private static final class TestStorage implements DataService {
    private final DataService storage = new InMemoryDataService();
    private int findCalls;
    private int saveCalls;
    private int deleteCalls;
    private RuntimeException failure;

    @Override
    public Optional<String> findDataByKey(String key) {
      findCalls++;
      checkFailure();
      return storage.findDataByKey(key);
    }

    @Override
    public void saveData(String key, String data) {
      saveCalls++;
      checkFailure();
      storage.saveData(key, data);
    }

    @Override
    public boolean deleteData(String key) {
      deleteCalls++;
      checkFailure();
      return storage.deleteData(key);
    }

    private void checkFailure() {
      if (failure != null) {
        throw failure;
      }
    }
  }
}