package com.docdoc.app

/**
 * Danh mục thể loại chuẩn xác khớp 100% với bản cũ (tts-app/www/library.js và gutenberg.js)
 * cho toàn bộ các nhà cung cấp sách & truyện (đã ẩn Standard Ebooks 'std' theo yêu cầu).
 */
object BookCategories {
    fun forSource(sourceId: String): List<Pair<String, String>> = when (sourceId) {
        "ws" -> listOf(
            "truyện ngắn" to "Truyện ngắn",
            "tiểu thuyết" to "Tiểu thuyết",
            "truyện cổ tích" to "Cổ tích",
            "thơ" to "Thơ",
            "lịch sử" to "Lịch sử",
            "văn học Việt Nam" to "Văn học VN"
        )
        "gb" -> listOf(
            "" to "Phổ biến nhất",
            "fiction" to "Tiểu thuyết",
            "adventure" to "Phiêu lưu",
            "science fiction" to "Khoa học VT",
            "mystery" to "Trinh thám",
            "history" to "Lịch sử",
            "children" to "Thiếu nhi"
        )
        "tf" -> listOf(
            "hot" to "Truyện hot",
            "moi" to "Mới cập nhật",
            "full" to "Truyện full",
            "tien-hiep" to "Tiên hiệp",
            "kiem-hiep" to "Kiếm hiệp",
            "ngon-tinh" to "Ngôn tình",
            "do-thi" to "Đô thị",
            "huyen-huyen" to "Huyền huyễn",
            "xuyen-khong" to "Xuyên không",
            "trinh-tham" to "Trinh thám",
            "truyen-ngan" to "Truyện ngắn"
        )
        "mtc" -> listOf(
            "hot" to "Truyện hot",
            "full" to "Truyện full",
            "tien-hiep-hay" to "Tiên hiệp hay",
            "kiem-hiep-hay" to "Kiếm hiệp hay",
            "tien-hiep" to "Tiên hiệp",
            "huyen-huyen" to "Huyền huyễn",
            "kiem-hiep" to "Kiếm hiệp",
            "he-thong" to "Hệ thống",
            "do-thi" to "Đô thị",
            "xuyen-khong" to "Xuyên không",
            "trong-sinh" to "Trọng sinh",
            "ngon-tinh" to "Ngôn tình",
            "trinh-tham" to "Trinh thám",
            "linh-di" to "Linh dị"
        )
        "ttv" -> listOf(
            "moi" to "Truyện mới",
            "tien-hiep" to "Tiên hiệp",
            "co-tien-hiep" to "Cổ tiên hiệp",
            "huyen-huyen" to "Huyền huyễn",
            "he-thong" to "Hệ thống",
            "vo-hiep" to "Võ hiệp",
            "di-nang" to "Dị năng",
            "di-gioi" to "Dị giới",
            "do-thi" to "Đô thị",
            "co-dai" to "Cổ đại",
            "xuyen-khong" to "Xuyên không",
            "trung-sinh" to "Trùng sinh",
            "vo-dich" to "Vô địch"
        )
        "mth" -> listOf(
            "tien-hiep" to "Tiên hiệp",
            "huyen-huyen" to "Huyền huyễn",
            "kiem-hiep" to "Kiếm hiệp",
            "full" to "Truyện full",
            "hot" to "Truyện hot",
            "moi" to "Mới cập nhật",
            "he-thong" to "Hệ thống",
            "do-thi" to "Đô thị",
            "ngon-tinh" to "Ngôn tình",
            "xuyen-khong" to "Xuyên không",
            "trong-sinh" to "Trọng sinh"
        )
        "ol" -> listOf(
            "classics" to "Kinh điển",
            "fiction" to "Tiểu thuyết",
            "adventure" to "Phiêu lưu",
            "science_fiction" to "Khoa học VT",
            "history" to "Lịch sử",
            "mystery" to "Trinh thám"
        )
        "ia" -> listOf(
            "popular" to "Phổ biến nhất",
            "recent" to "Mới tải lên",
            "fiction" to "Tiểu thuyết",
            "history" to "Lịch sử",
            "literature" to "Văn học"
        )
        "fb" -> listOf(
            "top" to "Phổ biến nhất",
            "recent" to "Mới nhất",
            "fiction" to "Tiểu thuyết",
            "adventure" to "Phiêu lưu",
            "science-fiction" to "Khoa học VT",
            "mystery" to "Trinh thám"
        )
        "ao3" -> listOf(
            "popular" to "Phổ biến nhất",
            "recent" to "Mới cập nhật",
            "fantasy" to "Kỳ ảo",
            "romance" to "Lãng mạn"
        )
        "rr" -> listOf(
            "trending" to "Thịnh hành",
            "popular-this-week" to "Hot tuần",
            "latest-updates" to "Mới cập nhật",
            "best-rated" to "Đánh giá cao",
            "complete" to "Đã hoàn thành"
        )
        else -> emptyList()
    }
}
