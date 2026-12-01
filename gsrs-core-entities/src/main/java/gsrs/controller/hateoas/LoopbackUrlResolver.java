    @Override
public Stream<Substance> parse(InputStream is,
                               ObjectNode settings,
                               JsonNode schema) {
        Stream.Builder<Substance> substanceStream = Stream.builder();

        String rawInput = readInputStreamAsString(is);

    if (rawInput == null || rawInput.isBlank()) {
            log.warn("Input stream is empty; no substances to import.");
            return substanceStream.build();
        }

        String cleanedInput = rawInput.trim();

    // Remove the Bundle header.
    if (header != null
            && !header.isEmpty()
            && cleanedInput.startsWith(header)) {
            cleanedInput = cleanedInput.substring(header.length());
        }

        String[] records;
        if (delimiter != null && !delimiter.isEmpty()) {
            records = cleanedInput.split(Pattern.quote(delimiter), -1);
        } else {
            records = new String[]{cleanedInput};
        }

        log.warn(
                "XSL import settings: header='{}', footer='{}', delimiter='{}', recordCount={}",
                header,
                footer,
                delimiter,
                records.length
        );

        for (int i = 0; i < records.length; i++) {
        String cleanedRecord = records[i] == null
                ? ""
                : records[i].trim();

        // The Bundle footer belongs only to the final record.
        if (i == records.length - 1
                && footer != null
                && !footer.isEmpty()
                && cleanedRecord.endsWith(footer)) {

            cleanedRecord = cleanedRecord.substring(
                    0,
                    cleanedRecord.length() - footer.length()
            ).trim();
            }

            if (cleanedRecord.isEmpty()) {
                continue;
            }

        log.warn(
                "Record {}: first={}, last={}",
                i,
                cleanedRecord.substring(
                        0,
                        Math.min(30, cleanedRecord.length())
                ),
                cleanedRecord.substring(
                        Math.max(0, cleanedRecord.length() - 30)
                )
        );

            try {
                String transformedJson = transform(cleanedRecord);
                if (transformedJson == null || transformedJson.isEmpty()) {
                log.warn(
                        "XSL transformation produced no output for record {}; skipping.",
                        i
                );
                    continue;
                }

                log.trace("Transformed record to JSON:\n{}", transformedJson);

            JsonNode currentRecord =
                    OBJECT_MAPPER.readTree(transformedJson);

            TransactionTemplate txManageConversion =
                    new TransactionTemplate(platformTransactionManager);

            txManageConversion.setPropagationBehavior(
                    TransactionDefinition.PROPAGATION_REQUIRES_NEW
            );

            Substance converted = txManageConversion.execute(
                    transactionStatus -> convertJsonNode(currentRecord)
            );

                if (converted != null) {
                log.trace(
                        "Converted JSON to substance with ID {}. It has {} names",
                        converted.getUuid(),
                        converted.names.size()
                );

                    substanceStream.add(converted);
                }

            } catch (Exception e) {
            throw new RuntimeException(
                    "Failed to parse input record using XSL template: "
                            + templateFile,
                    e
            );
            }
        }

        return substanceStream.build();
    }
