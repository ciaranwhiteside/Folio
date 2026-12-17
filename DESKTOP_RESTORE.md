# Windows library restoration

On 17 December 2026 the first verified book reached the library state in a median **3.1 ms**, down from **86.8 ms** at commit 7cd432d. Full restoration took 110.5 ms versus 112.4 ms. The total times overlap across runs. The improvement is in how soon verified books become available.

Folio publishes the first successful result immediately, then groups later results. A batch also flushes when a file finishes and at least 150 ms have elapsed since the previous publication. A blocking file read can still delay progress.

## Reproduce

Use Windows with JDK 21 and the Gutenberg archive at `build/gutenberg17.zim` (SHA-256 `d7df6be6da500ea4f3bb3156d52fb8be7edd6860973c12d3c5a2b177c1884bd5`). Allow 160 MiB plus normal Gradle build space. The test removes its temporary documents.

```powershell
$env:FOLIO_RESTORE_BENCH = '1'
try {
    .\gradlew.bat :desktop:test --tests LibraryRestoreBenchmark
    if ($LASTEXITCODE) { throw 'Benchmark failed' }
    Get-Content desktop/build/restore-micros.csv
} finally {
    Remove-Item Env:FOLIO_RESTORE_BENCH
}
```

The benchmark restores 40 distinct generated PDFs with 4 MiB of embedded data each and one real EPUB extracted from the ZIM. It measures time to the first nonempty StateFlow emission and completion of the restore loop. It checks exact library order and membership on every run. It excludes process startup, registry I/O, screen rendering and fixture generation. These are warm filesystem measurements, not cold launches or a comparison with Kiwix.

Seven measured runs follow one warmup. The final benchmark alternates verified and metadata-only control order. The control assigns known IDs without verification and is confined to tests. Median metadata-only restoration took 18.2 ms, so full verification added roughly 92 ms on this corpus. The earlier baseline used the verified path only.

| Run | Previous first µs | Previous total µs | First µs | Total µs | Metadata total µs |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 96607 | 123825 | 3118 | 119573 | 22391 |
| 2 | 93715 | 130658 | 3130 | 119642 | 20133 |
| 3 | 93026 | 118871 | 3172 | 116223 | 18201 |
| 4 | 86838 | 112388 | 2909 | 109324 | 18400 |
| 5 | 86580 | 110473 | 3495 | 110497 | 18097 |
| 6 | 85775 | 108786 | 2785 | 105822 | 16064 |
| 7 | 83367 | 106777 | 2736 | 106107 | 16046 |
