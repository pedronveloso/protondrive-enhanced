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

## Smart search

Names are also found by meaning, with EmbeddingGemma-2 (text only) run by LiteRT-LM. It is off unless
turned on in Settings.

| Part | Where |
|---|---|
| `TextEmbedder` and the states shown to the user | `domain` |
| LiteRT-LM, in its own module because it is built with a newer Kotlin than the app | `data-litert` |
| Model files, download, self-check, choice of hardware | `data`: `model/`, `download/`, `manager/` |
| One encrypted vector per name (`SearchEmbeddingEntity`), filled by `SearchEmbeddingWorker` | `data` |
| Ranking: `SearchScore`, and brute-force similarity in `SearchSessionFactory` | `domain`, `data` |

**Hardware.** The NPU is tried first (files compiled per Qualcomm chip), then the GPU, then the CPU.
One is used only after it answered a few known names sensibly; one that fails or crashes is not tried
again until the app is updated.

**Vector spaces.** The GPU and CPU give the same vectors. The NPU files give different ones, so every
stored vector carries what made it, and moving to other hardware redoes them. Each space has its own
similarity floor and ceiling (`EmbeddingModelCatalog.similarityRange`). They were measured on made-up
English names and may need tuning on real ones.

**What the model reads.** The raw file name (`title: none | text: …`). Adding the parent folder or
splitting the words apart made retrieval worse.

Measured on a Snapdragon 8 Elite (load time, time per name, memory of the test process):

| Hardware | Load | Per name | Memory |
|---|---|---|---|
| NPU | 0.5 s | 6 ms | ~60 MB |
| GPU | 3.4 s | 27 ms | ~515 MB |
| CPU | 0.7 s | 48 ms | ~410 MB |

The model is closed after a minute without use.

### Device tests

`data-litert` has instrumented tests comparing the hardware and measuring retrieval. They are skipped
unless the model files are on the device:

```bash
adb push embeddinggemma-2-text-270m.litertlm embeddinggemma-2-text-270m_Qualcomm_SM8750.litertlm /data/local/tmp/smartsearch/
./gradlew :drive:search:data-litert:connectedDebugAndroidTest
```

