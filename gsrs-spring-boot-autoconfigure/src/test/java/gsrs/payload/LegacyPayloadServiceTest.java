package gsrs.payload;

import gsrs.repository.FileDataRepository;
import gsrs.repository.PayloadRepository;
import gsrs.service.PayloadService;
import ix.core.models.Payload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static gsrs.service.PayloadService.PayloadPersistType.PERM;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class LegacyPayloadServiceTest {
    @TempDir
    Path directory;

    private final PayloadRepository payloadRepository = mock(PayloadRepository.class);
    private final FileDataRepository fileDataRepository = mock(FileDataRepository.class);
    private PayloadService service;

    @BeforeEach
    void setUp() throws IOException {
        LegacyPayloadConfiguration configuration = new LegacyPayloadConfiguration();
        configuration.setBase(directory.toFile());
        service = new LegacyPayloadService(payloadRepository, configuration, fileDataRepository);
        when(payloadRepository.findBySha1(anyString())).thenReturn(Optional.empty());
        when(payloadRepository.saveAndFlush(any(Payload.class))).thenAnswer(invocation -> {
            Payload payload = invocation.getArgument(0);
            payload.id = UUID.randomUUID();
            return payload;
        });
    }

    @Test
    void createsMetadataWithoutStoringContentEvenForPermanentPayload() throws IOException {
        Payload payload = service.createPayload("test.txt", "text/plain", "abc", PERM, false);

        assertNotNull(payload.id);
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", payload.sha1);
        assertEquals(3L, payload.size);
        assertEquals("test.txt", payload.name);
        assertEquals("text/plain", payload.mimeType);
        verify(payloadRepository).saveAndFlush(payload);
        verifyNoInteractions(fileDataRepository);
        assertDirectoryEmpty();
    }

    @Test
    void reusesMetadataWithoutFetchingExistingContent() throws IOException {
        Payload existing = new Payload();
        existing.id = UUID.randomUUID();
        when(payloadRepository.findBySha1(anyString())).thenReturn(Optional.of(existing));

        assertSame(existing, service.createPayload("test.txt", "text/plain",
                "abc".getBytes(StandardCharsets.UTF_8), PERM, false));

        verify(payloadRepository, never()).saveAndFlush(any());
        verifyNoInteractions(fileDataRepository);
        assertDirectoryEmpty();
    }

    @Test
    void originalOverloadStillStoresContent() throws IOException {
        Payload payload = service.createPayload("test.txt", "text/plain", "abc");

        assertEquals("abc", Files.readString(directory.resolve(payload.id.toString())));
        verifyNoInteractions(fileDataRepository);
    }

    @Test
    void removesTemporaryFileWhenReadingFails() {
        InputStream failing = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("read failed");
            }
        };

        assertThrows(IOException.class,
                () -> service.createPayload("test.txt", "text/plain", failing, PERM, false));

        verifyNoInteractions(payloadRepository, fileDataRepository);
        assertDirectoryEmpty();
    }

    private void assertDirectoryEmpty() {
        try (Stream<Path> files = Files.list(directory)) {
            assertEquals(0L, files.count());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }
}
