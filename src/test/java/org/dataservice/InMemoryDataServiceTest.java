package org.dataservice;

import org.dataservice.api.DataService;
import org.dataservice.core.InMemoryDataService;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemoryDataServiceTest {
  private final DataService service = new InMemoryDataService();

  @Test
  void savesReplacesFindsAndDeletesValue() {
    assertEquals(Optional.empty(), service.findDataByKey("key"));

    service.saveData("key", "old");
    assertEquals(Optional.of("old"), service.findDataByKey("key"));

    service.saveData("key", "new");
    assertEquals(Optional.of("new"), service.findDataByKey("key"));

    assertTrue(service.deleteData("key"));
    assertEquals(Optional.empty(), service.findDataByKey("key"));
    assertFalse(service.deleteData("key"));
  }

  @Test
  void rejectsNullKeysAndValues() {
    assertThrows(NullPointerException.class, () -> service.findDataByKey(null));
    assertThrows(NullPointerException.class, () -> service.saveData(null, "value"));
    assertThrows(NullPointerException.class, () -> service.saveData("key", null));
    assertThrows(NullPointerException.class, () -> service.deleteData(null));
  }
}