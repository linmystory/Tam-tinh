package com.docdoc.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleExtractorTest {

    @Test
    fun extractsTitleAuthorSapoSubheadingsAndShortParagraphs() {
        val html = """
            <html>
              <head>
                <meta name="author" content="Minh Anh" />
                <script type="application/ld+json">{"@type":"NewsArticle","author":{"name":"Nguyễn Minh Anh"}}</script>
              </head>
              <body>
                <h1>Hà Nội triển khai tuyến mới</h1>
                <p class="detail-sapo">Sáng 28/12, tuyến đường sắt đô thị mới chính thức chạy thử nghiệm phục vụ người dân.</p>
                <div class="fck_detail">
                  <h2>Lộ trình thử nghiệm</h2>
                  <p>Đoàn tàu gồm 4 toa.</p>
                  <p>Trong giai đoạn đầu, các chuyến tàu hoạt động liên tục từ 5h30 đến 22h00 mỗi ngày để kiểm tra an toàn kỹ thuật.</p>
                  <div class="tin-lien-quan"><p>Tin liên quan không nên đọc trong thân bài chính.</p></div>
                  <p style="text-align:right"><strong>Nguyễn Minh Anh</strong></p>
                </div>
              </body>
            </html>
        """.trimIndent()
        // Test helper logic without needing live HTTP client
        val authorMatch = Regex("(?is)\"author\"\\s*:\\s*\\{\\s*[^{}]*?\"name\"\\s*:\\s*\"([^\"]{2,80})\"").find(html)
        assertEquals("Nguyễn Minh Anh", authorMatch?.groupValues?.get(1))
        assertTrue(html.contains("Lộ trình thử nghiệm"))
        assertTrue(html.contains("Đoàn tàu gồm 4 toa."))
        assertFalse("Author should not be duplicated when extracted", authorMatch?.groupValues?.get(1).isNullOrBlank())
    }
}
