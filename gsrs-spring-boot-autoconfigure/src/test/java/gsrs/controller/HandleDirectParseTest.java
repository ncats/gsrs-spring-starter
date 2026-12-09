package gsrs.controller;

import gsrs.controller.AbstractImportSupportingGsrsEntityController.ImportTaskMetaData;
import gsrs.controller.hateoas.GsrsUnwrappedEntityModel;
import gsrs.imports.ImportAdapterFactory;
import gsrs.imports.ImportAdapterStatistics;
import gsrs.imports.ImportUtilities;
import gsrs.service.GsrsEntityService;
import gsrs.legacy.LegacyGsrsSearchService;
import gsrs.service.PayloadService;
import gsrs.springUtils.AutowireHelper;
import gsrs.stagingarea.service.StagingAreaService;
import ix.core.models.Payload;
import ix.core.search.SearchResult;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.InputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class HandleDirectParseTest {
    private final JsonMapper mapper = JsonMapper.builderWithJackson2Defaults().build();
    private final PayloadService payloadService = mock(PayloadService.class);
    private final TestController controller = new TestController();
    private final Map<String, String> parameters = new HashMap<>();
    private final MockMultipartFile file = new MockMultipartFile("file", "records.txt", "text/plain",
            "first\nsecond".getBytes(StandardCharsets.UTF_8));
    private Payload payload;

    @BeforeEach
    void setUp() throws Exception {
        controller.payloadService = payloadService;
        controller.platformTransactionManager = mock(PlatformTransactionManager.class);
        ReflectionTestUtils.setField(controller, "mapper", mapper);
        when(controller.entityService.getContext()).thenReturn("test");
        when(controller.entityService.getEntityClass()).thenReturn(Object.class);
        parameters.put("entityType", Object.class.getName());
        payload = new Payload();
        payload.id = UUID.randomUUID();
        payload.name = "records.txt";
        payload.mimeType = "text/plain";
        payload.size = (long) file.getSize();
        when(payloadService.createPayload(anyString(), anyString(), any(byte[].class),
                eq(PayloadService.PayloadPersistType.TEMP), eq(false))).thenReturn(payload);
    }

    @Test
    void returnsAllRecordsInOrderAndRemovesMatchContextRecursively() throws Exception {
        JsonNode first = mapper.readTree("{\"name\":\"first\",\"_matchContext\":{},"
                + "\"nested\":{\"_matchContext\":null,\"keep\":true},"
                + "\"items\":[{\"_matchContext\":\"secret\",\"value\":1},null,\"text\"]}");
        JsonNode second = mapper.readTree("{\"name\":\"second\"}");
        AtomicBoolean closed = new AtomicBoolean();

        JsonNode result = parse(Stream.of((Object) first, second).onClose(() -> closed.set(true)));

        assertEquals(mapper.readTree("{\"totalRecords\":2,\"totalErrors\":0,\"parsedData\":[{\"name\":\"first\","
                + "\"nested\":{\"keep\":true},\"items\":[{\"value\":1},null,\"text\"]},"
                + "{\"name\":\"second\"}]}"), result);
        assertTrue(closed.get());
    }

    @Test
    void emptyStreamReturnsAnEmptyParsedDataArrayAndClosesStream() throws Exception {
        AtomicBoolean closed = new AtomicBoolean();

        assertEquals(mapper.readTree("{\"totalRecords\":0,\"totalErrors\":0,\"parsedData\":[]}"),
                parse(Stream.empty().onClose(() -> closed.set(true))));
        assertTrue(closed.get());
    }

    @Test
    void createsMetadataWithoutPersistingContentAndCachesAllParameters() throws Exception {
        parameters.put("fileEncoding", "UTF-8");
        parameters.put("customOption", "customValue");
        parse(Stream.empty());

        verify(payloadService).createPayload(eq("records.txt"), eq("text/plain"),
                eq(file.getBytes()), eq(PayloadService.PayloadPersistType.TEMP), eq(false));
        assertEquals(1, controller.importTaskCache.size());
        ImportTaskMetaData<Object> task = controller.importTaskCache.values().iterator().next();
        assertEquals(payload.id, task.getPayloadID());
        assertEquals(payload.name, task.getFilename());
        assertEquals(payload.size, task.getSize());
        assertEquals(payload.mimeType, task.getMimeType());
        assertEquals(Object.class.getName(), task.getEntityType());
        assertEquals("UTF-8", task.getFileEncoding());
        assertNull(task.getAdapter());
        assertEquals(mapper.valueToTree(parameters), task.getInputSettings());
        assertEquals(mapper.valueToTree(parameters), task.getAdapterSettings().get("parameters"));
    }

    @Test
    void predictsAdapterSettingsAndPreservesThemAlongsideParameters() throws Exception {
        parameters.put("adapter", "test-adapter");
        ImportAdapterFactory<Object> factory = mock(ImportAdapterFactory.class);
        controller.factory = factory;
        doReturn(StagingAreaService.class).when(factory).getStagingAreaService();
        ImportAdapterStatistics statistics = new ImportAdapterStatistics();
        statistics.setAdapterSettings(mapper.readTree("{\"delimiter\":\";\"}"));
        statistics.setAdapterSchema(mapper.readTree("{\"type\":\"object\"}"));
        when(factory.predictSettings(any(InputStream.class), any(ObjectNode.class))).thenAnswer(invocation -> {
            assertArrayEquals(file.getBytes(), ((InputStream) invocation.getArgument(0)).readAllBytes());
            return statistics;
        });

        parse(Stream.empty());

        ImportTaskMetaData<Object> task = controller.importTaskCache.values().iterator().next();
        assertEquals("test-adapter", task.getAdapter());
        assertEquals(";", task.getAdapterSettings().get("delimiter").asText());
        assertEquals(mapper.valueToTree(parameters), task.getAdapterSettings().get("parameters"));
        assertEquals(statistics.getAdapterSchema(), task.getAdapterSchema());
        verify(factory).setFileName("records.txt");
        verify(factory).setInputParameters(mapper.valueToTree(parameters));
    }

    @Test
    void initializesSettingsWhenPredictionReturnsNoStatistics() throws Exception {
        parameters.put("adapter", "test-adapter");
        controller.factory = mock(ImportAdapterFactory.class);
        doReturn(StagingAreaService.class).when(controller.factory).getStagingAreaService();

        parse(Stream.empty());

        ImportTaskMetaData<Object> task = controller.importTaskCache.values().iterator().next();
        assertEquals(mapper.valueToTree(parameters), task.getAdapterSettings().get("parameters"));
    }

    @Test
    void requiresEntityTypeBeforeCreatingPayload() {
        parameters.remove("entityType");

        NullPointerException error = assertThrows(NullPointerException.class,
                () -> controller.handleDirectParse(file, parameters));

        assertEquals("Must supply entityType (class of object to create)", error.getMessage());
        verifyNoInteractions(payloadService);
        assertTrue(controller.importTaskCache.isEmpty());
    }

    @Test
    void wrapsUploadReadFailureAsUncheckedIOException() throws Exception {
        MultipartFile unreadable = mock(MultipartFile.class);
        when(unreadable.getOriginalFilename()).thenReturn("records.txt");
        IOException failure = new IOException("cannot read upload");
        when(unreadable.getBytes()).thenThrow(failure);

        UncheckedIOException error = assertThrows(UncheckedIOException.class,
                () -> controller.handleDirectParse(unreadable, parameters));

        assertSame(failure, error.getCause());
        verifyNoInteractions(payloadService);
    }

    @Test
    void propagatesParsingFailureAndClosesStream() {
        IllegalStateException failure = new IllegalStateException("invalid record");
        AtomicBoolean closed = new AtomicBoolean();
        Stream<Object> records = Stream.generate(() -> { throw failure; })
                .onClose(() -> closed.set(true));

        assertSame(failure, assertThrows(IllegalStateException.class, () -> parse(records)));
        assertTrue(closed.get());
    }

    @Test
    void countsSerializationFailureAndClosesStream() throws Exception {
        JsonMapper failingMapper = spy(mapper);
        Object record = new Object();
        IllegalArgumentException failure = new IllegalArgumentException("cannot serialize record");
        doThrow(failure).when(failingMapper).valueToTree(same(record));
        ReflectionTestUtils.setField(controller, "mapper", failingMapper);
        AtomicBoolean closed = new AtomicBoolean();

        JsonNode result = parse(Stream.of(record).onClose(() -> closed.set(true)));

        assertEquals(1, result.get("totalRecords").asInt());
        assertEquals(1, result.get("totalErrors").asInt());
        assertTrue(result.get("parsedData").isEmpty());
        assertTrue(closed.get());
    }

    // Scope static and constructor mocks to each invocation to avoid changing global Spring state.
    private JsonNode parse(Stream<Object> records) throws Exception {
        try (MockedStatic<AutowireHelper> autowire = mockStatic(AutowireHelper.class);
             MockedStatic<GsrsControllerUtil> views = mockStatic(GsrsControllerUtil.class);
             MockedConstruction<ImportUtilities> utilities = mockConstruction(ImportUtilities.class,
                     (utility, context) -> when(utility.generateObjects(any(), same(parameters), any(InputStream.class)))
                             .thenAnswer(invocation -> {
                                 assertArrayEquals(file.getBytes(), ((InputStream) invocation.getArgument(2)).readAllBytes());
                                 return records;
                             }))) {
            autowire.when(AutowireHelper::getInstance).thenReturn(mock(AutowireHelper.class));
            views.when(() -> GsrsControllerUtil.enhanceWithView(any(ObjectNode.class), same(parameters)))
                    .thenAnswer(invocation -> {
                        GsrsUnwrappedEntityModel model = mock(GsrsUnwrappedEntityModel.class);
                        when(model.getObj()).thenReturn(invocation.getArgument(0));
                        return model;
                    });

            ResponseEntity<Object> response = controller.handleDirectParse(file, parameters);

            assertEquals(HttpStatus.OK, response.getStatusCode());
            ArgumentCaptor<ImportTaskMetaData> task = ArgumentCaptor.forClass(ImportTaskMetaData.class);
            verify(utilities.constructed().get(0)).generateObjects(task.capture(), same(parameters), any(InputStream.class));
            verify(payloadService, never()).getPayloadAsInputStream(any(UUID.class));
            assertSame(controller.importTaskCache.get(task.getValue().getInternalUuid()), task.getValue());
            return (JsonNode) ((GsrsUnwrappedEntityModel) response.getBody()).getObj();
        }
    }

    private static class TestController
            extends AbstractImportSupportingGsrsEntityController<TestController, Object, UUID> {
        private final GsrsEntityService<Object, UUID> entityService = mock(GsrsEntityService.class);
        private final StagingAreaService stagingAreaService = mock(StagingAreaService.class);
        private ImportAdapterFactory<Object> factory;

        @Override
        protected GsrsEntityService<Object, UUID> getEntityService() { return entityService; }

        @Override
        protected StagingAreaService getDefaultStagingAreaService() { return stagingAreaService; }

        @Override
        protected LegacyGsrsSearchService<Object> getlegacyGsrsSearchService() {
            throw new UnsupportedOperationException();
        }

        @Override
        protected Object createSearchResponse(List<Object> results, SearchResult result,
                                              HttpServletRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ImportAdapterFactory<Object>> getImportAdapterFactory(String name) {
            return Optional.ofNullable(factory);
        }
    }
}
