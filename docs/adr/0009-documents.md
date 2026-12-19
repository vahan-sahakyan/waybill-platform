# ADR 9: documents go straight to the bucket

**Status:** accepted

## Context

Traders attach invoices up to 10 MB. Through the service, every upload holds memory and a thread for as long as the trader's connection is slow.

## Decision

1. The trader announces name, type, size and SHA-256. The service stores a row and answers with a signed address, good for 10 minutes
2. The file goes to the bucket. Size, type and checksum are part of the signature, so another file is refused
3. The trader says it is done, the service asks the bucket and marks the row

- The same file twice is one document: `UNIQUE (declaration_id, sha256)`
- A signed address used again can only write the same bytes
- Downloads get an address good for 1 minute, and are saved, not opened in the browser
- What was announced and never finished is removed after an hour. The row first, then the file
- Nothing can be added once a declaration is assessed or rejected, and nothing can be removed

## What it costs

- Three calls instead of one
- Whoever has a signed address can use it until it ends
- A crash during cleanup leaves a file nobody refers to
- Files are not scanned for viruses, and the type is what the trader says it is
