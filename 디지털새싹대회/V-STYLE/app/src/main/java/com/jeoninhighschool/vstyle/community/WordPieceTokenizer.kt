package com.jeoninhighschool.vstyle.community

/**
 * KcELECTRA(BertTokenizer, do_lower_case=false)와 같은 결과를 내는 WordPiece 토크나이저.
 * 학습에 쓴 HuggingFace 토크나이저와 한 글자라도 다르면 모델 입력이 달라지므로, WordPieceTokenizerTest가 정답 파일과 비교한다.
 */
class WordPieceTokenizer(vocabLines: List<String>) {

    private val vocab: Map<String, Int> = HashMap<String, Int>(vocabLines.size * 2).also { map ->
        vocabLines.forEachIndexed { index, token -> map[token.trimEnd('\r', '\n')] = index }
    }

    private val clsId = idOf(CLS)
    private val sepId = idOf(SEP)
    private val unkId = idOf(UNK)

    private fun idOf(token: String): Int = vocab[token] ?: throw IllegalArgumentException("vocab에 $token 이 없습니다")

    /** [CLS] + 본문 + [SEP]. 길이가 [maxLen]을 넘으면 본문을 잘라낸다. */
    fun encode(text: String, maxLen: Int): LongArray {
        val body = ArrayList<Int>()
        for (word in basicTokenize(text)) {
            wordPiece(word, body)
            if (body.size >= maxLen - 2) break
        }
        val n = minOf(body.size, maxLen - 2)
        val ids = LongArray(n + 2)
        ids[0] = clsId.toLong()
        for (i in 0 until n) ids[i + 1] = body[i].toLong()
        ids[n + 1] = sepId.toLong()
        return ids
    }

    private fun wordPiece(word: String, out: MutableList<Int>) {
        val chars = word.codePoints().toArray()
        if (chars.size > MAX_WORD_CHARS) { out.add(unkId); return }
        val pieces = ArrayList<Int>()
        var start = 0
        while (start < chars.size) {
            var end = chars.size
            var found = -1
            while (start < end) {
                val sub = String(chars, start, end - start)
                val id = vocab[if (start > 0) "##$sub" else sub]
                if (id != null) { found = id; break }
                end--
            }
            if (found < 0) { out.add(unkId); return }
            pieces.add(found)
            start = end
        }
        out.addAll(pieces)
    }

    /** 제어문자 제거, 공백 통일, 한자 앞뒤 띄우기, 공백으로 나눈 뒤 구두점을 따로 떼어 낸다. */
    private fun basicTokenize(text: String): List<String> {
        val sb = StringBuilder(text.length + 8)
        text.codePoints().forEach { cp ->
            when {
                cp == 0 || cp == 0xFFFD || isControl(cp) -> Unit
                isWhitespace(cp) -> sb.append(' ')
                isCjk(cp) -> sb.append(' ').appendCodePoint(cp).append(' ')
                else -> sb.appendCodePoint(cp)
            }
        }
        val tokens = ArrayList<String>()
        for (piece in sb.toString().split(' ')) {
            if (piece.isEmpty()) continue
            val cur = StringBuilder()
            piece.codePoints().forEach { cp ->
                if (isPunctuation(cp)) {
                    if (cur.isNotEmpty()) { tokens.add(cur.toString()); cur.setLength(0) }
                    tokens.add(String(Character.toChars(cp)))
                } else {
                    cur.appendCodePoint(cp)
                }
            }
            if (cur.isNotEmpty()) tokens.add(cur.toString())
        }
        return tokens
    }

    private fun isWhitespace(cp: Int): Boolean =
        cp == ' '.code || cp == '\t'.code || cp == '\n'.code || cp == '\r'.code ||
            Character.getType(cp) == Character.SPACE_SEPARATOR.toInt()

    private fun isControl(cp: Int): Boolean {
        if (cp == '\t'.code || cp == '\n'.code || cp == '\r'.code) return false
        return when (Character.getType(cp).toByte()) {
            Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED -> true
            else -> false
        }
    }

    private fun isPunctuation(cp: Int): Boolean {
        if (cp in 33..47 || cp in 58..64 || cp in 91..96 || cp in 123..126) return true
        return when (Character.getType(cp).toByte()) {
            Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
            Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
            Character.OTHER_PUNCTUATION -> true
            else -> false
        }
    }

    private fun isCjk(cp: Int): Boolean =
        cp in 0x4E00..0x9FFF || cp in 0x3400..0x4DBF || cp in 0x20000..0x2A6DF || cp in 0x2A700..0x2B73F ||
            cp in 0x2B740..0x2B81F || cp in 0x2B820..0x2CEAF || cp in 0xF900..0xFAFF || cp in 0x2F800..0x2FA1F

    private companion object {
        const val CLS = "[CLS]"
        const val SEP = "[SEP]"
        const val UNK = "[UNK]"
        const val MAX_WORD_CHARS = 100
    }
}
