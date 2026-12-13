# File name search

On-device search of file names in "My files". The index lives in `DriveDatabase` (tables
`SearchIndexEntryEntity`, `SearchCrawlFolderEntity`, `SearchDownloadedLinkEntity`,
`SearchKeyEntity`) and survives app launches. File names are stored encrypted (AES-256-GCM, per-user
data key wrapped by Android Keystore); the index is wiped on logout, when Search is turned off in
Settings and when the feature flag is turned off.

## Known limitation: storage on large accounts

The crawler lists every folder in "My files" and saves the full link rows (`LinkEntity`) so that
events for those links keep being applied. A link row is about 4 KB on disk, so the database grows
with the number of files and folders:

| Files and folders | Approximate growth |
|---|---|
| 4,000 | ~16 MB (measured: 38 MB database at ~3.8k links) |
| 100,000 | ~400 MB (estimate) |

Crawl speed measured on a large account: about 10 names per second, ~250 ms between pages.

This is accepted for now and nothing limits it. Options if it becomes a problem:

- cap the number of indexed entries or the size of the index;
- index names only, without keeping full link rows (the search results would then need to fetch
  link details when shown);
- the database file may not shrink after the index is wiped (free pages are reused), which was not
  measured.

## Known limitation: first search is slow

Results are read as full decrypted links, one read per result plus one per ancestor folder. On a
cold start this takes tens of seconds for a query matching ~50 files; a spinner is shown meanwhile.
Reads are cached for the life of the screen.
