package com.rift.protocol

/**
 * Penerima peristiwa dari [RfbClient]. Seluruh callback dipanggil pada thread yang menjalankan
 * [RfbClient.runLoop], berurutan, dan wajib selesai cepat tanpa menahan referensi ke buffer
 * yang diberikan (buffer dipakai ulang).
 */
interface RfbListener {

    /** Ukuran desktop berubah (pseudo-encoding DesktopSize). Isi framebuffer menjadi tidak terdefinisi. */
    fun onDesktopSize(width: Int, height: Int) {}

    /** Satu FramebufferUpdate dimulai dan berisi [rectCount] persegi. */
    fun onUpdateStart(rectCount: Int) {}

    /**
     * Baris piksel mentah untuk area (x, y) selebar [width] sebanyak [rows] baris.
     * Data berada di [pixels] mulai [offset] sepanjang `width * rows * 4` byte dalam
     * [PixelFormat.RGBX8888]. Satu persegi Raw dapat dikirim sebagai beberapa pita.
     */
    fun onRawRows(x: Int, y: Int, width: Int, rows: Int, pixels: ByteArray, offset: Int) {}

    /** Isi area dengan satu warna; [color] adalah 4 byte piksel RGBX dalam urutan memori (little-endian Int). */
    fun onFillRect(x: Int, y: Int, width: Int, height: Int, color: Int) {}

    /**
     * Gambar kursor baru dari server (pseudo-encoding Cursor). [rgba] berisi `width * height * 4`
     * byte R, G, B, A (alfa 0 atau 255 dari mask). Ukuran 0 berarti kursor disembunyikan.
     * Array baru untuk tiap panggilan sehingga boleh disimpan.
     */
    fun onCursor(hotX: Int, hotY: Int, width: Int, height: Int, rgba: ByteArray) {}

    /** Salin area dari (srcX, srcY) ke (dstX, dstY); sumber dan tujuan boleh tumpang tindih. */
    fun onCopyRect(dstX: Int, dstY: Int, width: Int, height: Int, srcX: Int, srcY: Int) {}

    /** Seluruh persegi pada update sudah dikirim ke listener. */
    fun onUpdateEnd() {}

    fun onBell() {}

    /** Teks clipboard dari server (ISO-8859-1 sesuai RFC 6143). */
    fun onServerCutText(text: String) {}
}
