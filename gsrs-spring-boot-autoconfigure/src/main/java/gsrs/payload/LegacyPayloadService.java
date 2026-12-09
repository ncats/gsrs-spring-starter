package gsrs.payload;

import gov.nih.ncats.common.io.IOUtil;
import gsrs.repository.FileDataRepository;
import gsrs.repository.PayloadRepository;
import gsrs.service.PayloadService;
import ix.core.models.FileData;
import ix.core.models.Payload;
import ix.utils.Util;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Optional;
import java.util.UUID;

/**
 * Payload Service implementation that uses the legacy
 * GSRS 2.x Payload table and payload folder under the
 * ginas home directory to save and return Files.
 */

@Slf4j
public class LegacyPayloadService implements PayloadService {

    private final PayloadRepository payloadRepository;
    private final FileDataRepository fileDataRepository;
    private final LegacyPayloadConfiguration configuration;
    @Autowired
    public LegacyPayloadService(PayloadRepository payloadRepository,
                                LegacyPayloadConfiguration configuration, FileDataRepository fileDataRepository) throws IOException {
        this.payloadRepository = payloadRepository;
        this.configuration = configuration;
        this.fileDataRepository = fileDataRepository;
        if(configuration.getBase() !=null){
            Files.createDirectories(configuration.getBase().toPath());
        }
    }

    @Override
    @Transactional
    public Payload createPayload(String name, String mime, InputStream content, PayloadPersistType persistType) throws IOException {
        return createPayload(name, mime, content, persistType, true);
    }

    @Override
    @Transactional
    public Payload createPayload(String name, String mime, InputStream content, PayloadPersistType persistType,
                                 boolean persistFile) throws IOException {
        //Take from GSRS 2.7 PayloadFactory (with minor adjustments)
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA1");
        }catch(NoSuchAlgorithmException e){
            throw new IOException(e);
        }
        File tmp = persistFile ? File.createTempFile("___", ".tmp", configuration.getBase()) : null;
        Payload payload = null;
        try {
            long size = 0L;
            try (OutputStream fos = tmp == null ? OutputStream.nullOutputStream()
                    : new BufferedOutputStream(new FileOutputStream(tmp));
                 InputStream in = new DigestInputStream(new BufferedInputStream(content), md)) {
                //default buffersize of BufferedOutputStream is 8K
                byte[] buf = new byte[8192];

                size = 0L;
                int bytesRead = 0;
                while ((bytesRead = in.read(buf)) > 0) {
                    fos.write(buf, 0, bytesRead);
                    size += bytesRead;
                }
            }
            String sha1 = Util.toHex(md.digest());
            Optional<File> preExistingFile = Optional.empty();
            Optional<Payload> preExistingPayload = payloadRepository.findBySha1(sha1);
            if (preExistingPayload.isPresent()) {
                payload = preExistingPayload.get();
                if (persistFile) {
                    preExistingFile = getPayloadAsFile(payload);
                }
            }

            if (payload == null) {
                payload = new Payload();
                payload.sha1 = sha1;
                payload.size = size;
                payload.name = name;
                payload.mimeType = mime;
                payload = payloadRepository.saveAndFlush(payload);
            }
            if (persistFile && !preExistingFile.isPresent()) {
                persistFile(tmp, payload, persistType);
            }
        }finally {
            if (tmp != null) {
                log.trace("About to delete file {}", tmp.toPath());
                Files.deleteIfExists(tmp.toPath());
            }
        }
        return payload;
    }

    private File persistFile(File tmpFile, Payload payload, PayloadPersistType ptype) throws IOException {
        //file system persist
        //this was copied from GSRS 2.7 PayloadPlugin with minor adjustments

        //TODO does this belong here or in the configuration? maybe here? and make the configuration object a thin model?
        File saveFile = configuration.createNewSaveFileFor(payload);
        log.trace("going to move file {} to {}", tmpFile.toPath(), saveFile.toPath());
        Files.move(tmpFile.toPath(), saveFile.toPath(), StandardCopyOption.ATOMIC_MOVE);

        //database persist
        if(ptype==PayloadPersistType.PERM){
            if(configuration.shouldPersistInDb()){
                Optional<FileData> found = fileDataRepository.findBySha1(payload.sha1);
                if (!found.isPresent()){
                    try {
                        FileData fd = new FileData();
//                        fd.data=inputStreamToByteArray(getPayloadAsStream(payload));
                        //katzelda: we have the file already just use it
                        fd.data= Files.readAllBytes(saveFile.toPath());
                        fd.mimeType=payload.mimeType;
                        fd.sha1=payload.sha1;
                        fd.size=payload.size;
                        fileDataRepository.saveAndFlush(fd);
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                }
            }else{
                Optional<File> newLoc = configuration.createNewPersistFileFor(payload);
                if(newLoc.isPresent()){
                    try {
                        Files.copy(saveFile.toPath(),newLoc.get().toPath());
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                }

            }
        }
        return saveFile;
    }
    @Override
    @Transactional
    public Optional<InputStream> getPayloadAsInputStream(UUID payloadId) throws IOException {
        Optional<File> existingFile = configuration.getExistingFileFor(payloadId);
        if(existingFile.isPresent()){
            return Optional.of(new FileInputStream(existingFile.get()));
        }
        //if we can't find it look in db
        Optional<Payload> opt = payloadRepository.findById(payloadId);
        if(!opt.isPresent()){
            return Optional.empty();
        }
        return getPayloadAsInputStream(opt.get());
    }
    @Override
    public Optional<InputStream> getPayloadAsInputStream(Payload payload) throws IOException {
        //this is almost the same as getAsFile except we do some different handling of db fetching to inputstream
        Optional<File> existingFile = configuration.getExistingFileFor(payload);
        if(existingFile.isPresent()){
            return Optional.of(new FileInputStream(existingFile.get()));
        }
        if(configuration.shouldPersistInDb()){
            //check db
            Optional<FileData> data = fileDataRepository.findBySha1(payload.sha1);
            if(data.isPresent()){
                return Optional.of(new ByteArrayInputStream(data.get().data));
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<File> getPayloadAsFile(Payload payload) throws IOException{
        Optional<File> existingFile = configuration.getExistingFileFor(payload);
        if(existingFile.isPresent()){
            return existingFile;
        }
        if(configuration.shouldPersistInDb()){
            //check db
            Optional<FileData> data = fileDataRepository.findBySha1(payload.sha1);
            if(data.isPresent()){
                    //save to temp file?
                File tmp = File.createTempFile("___", ".tmp", configuration.getBase());
                try(InputStream in = new BufferedInputStream(new ByteArrayInputStream(data.get().data));
                    OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp))
                ){
                    IOUtil.copy(in, out);
                }
                return Optional.of(tmp);
            }
        }
        return Optional.empty();
    }
}
