# SPIKES — status

Belum ada yang dijalankan di POCO X7 Pro. Kode probing ada di `camera/capability/CapabilityProbe.kt`
(`CapabilityReport.toJson()` memuat ringkasan S-01).

| ID | Status | Catatan |
|---|---|---|
| S-01 stream 4:3 ≥ 1920 @30fps | BELUM DIUJI | Jalankan probe, lihat `S01_dual_source`. Bila "TIDAK ADA": berhenti sebelum Fase 5 (Agent §10.1). |
| S-02 HEVC Main10 via surface | BELUM DIUJI | EglCore mencoba config RGBA1010102; fallback 8-bit + pesan. |
| S-03 RAW/DNG | BELUM DIIMPLEMENTASI | `PhotoController.rawSupported=false`; opsi RAW tersembunyi (AC-05.3). |
| S-04 OIS+EIS bersamaan | BELUM DIUJI | Status nyata dibaca dari CaptureResult (`Camera2Session.stab`). |

## Celah spesifikasi (butuh keputusan pemilik)
1. **4K 16:9 vs portrait terkunci (D-04).** Semua crop dihitung di ruang upright (portrait). Crop 16:9 dari sumber
   portrait 4K hanya ~2160 px lebar, jadi file 3840×2160 akan *upscale*. Default sementara: ditandai upscale + peringatan.
2. **Folder LUT** `DCIM/TwinCam/LUT/` untuk file non-media bisa ditolak MediaStore (lihat TODO(verify) di `LutWriter`).
3. **Histogram** (AC-09.3): toggle ada, pass GL `AnalysisPass` belum ditulis.
