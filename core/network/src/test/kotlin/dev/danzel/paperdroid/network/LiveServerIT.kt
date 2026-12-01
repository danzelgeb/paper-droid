package dev.danzel.paperdroid.network

import dev.danzel.paperdroid.model.CustomFieldQuery
import dev.danzel.paperdroid.model.FilterState
import dev.danzel.paperdroid.model.Permissions
import dev.danzel.paperdroid.model.RuleQuery
import dev.danzel.paperdroid.model.SavedView
import dev.danzel.paperdroid.model.SearchMode
import dev.danzel.paperdroid.model.SortField
import dev.danzel.paperdroid.model.Sorting
import dev.danzel.paperdroid.model.Tag
import dev.danzel.paperdroid.model.TagFilter
import dev.danzel.paperdroid.model.TaskStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * End-to-end against a real Paperless-ngx. Run with
 * `PAPERLESS_IT_URL=http://127.0.0.1:18000 PAPERLESS_IT_USER=admin PAPERLESS_IT_PASSWORD=… ./gradlew :core:network:test`.
 */
class LiveServerIT {
    private val url = System.getenv("PAPERLESS_IT_URL")

    private fun pdf(text: String): ByteArray {
        val content = "BT /F1 24 Tf 72 720 Td ($text) Tj ET"
        val objs = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
            "<< /Length ${content.length} >>\nstream\n$content\nendstream",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        )
        val sb = StringBuilder("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()
        objs.forEachIndexed { i, o -> offsets += sb.length; sb.append("${i + 1} 0 obj\n$o\nendobj\n") }
        val xref = sb.length
        sb.append("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { sb.append("%010d 00000 n \n".format(it)) }
        sb.append("trailer\n<< /Size ${objs.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return sb.toString().toByteArray()
    }

    @Test fun fullFlow() = runBlocking {
        assumeTrue("PAPERLESS_IT_URL not set", url != null)
        val base = (ServerUrl.derive(url!!) as ServerUrl.Result.Ok).url
        val http = HttpClients.base()
        val login = LoginService(http)

        // probe + login
        val probe = login.probe(base, emptyList())
        println("probe: $probe")
        assertTrue(probe is LoginService.ProbeResult.Ok)
        val api = (probe as LoginService.ProbeResult.Ok).apiVersion
        // token login is throttled server-side; allow passing a token to avoid repeated logins
        val tok = System.getenv("PAPERLESS_IT_TOKEN")?.let { LoginService.TokenResult.Ok(it) }
            ?: login.passwordLogin(base, emptyList(), api, System.getenv("PAPERLESS_IT_USER") ?: "admin", System.getenv("PAPERLESS_IT_PASSWORD") ?: "admin123", null)
        assertTrue("$tok", tok is LoginService.TokenResult.Ok)

        val client = PaperlessClient(ConnectionConfig(base, (tok as LoginService.TokenResult.Ok).token), http)
        val v = client.detectVersion()
        println("versions: $v features: ${client.features}")
        val p = PaperlessApi(client)

        val ui = p.uiSettings()
        assertEquals("admin", ui.user.username)
        assertTrue(ui.user.isSuperuser)
        println("permissions: ${ui.permissions.size}, title=${ui.appTitle}")

        // master data
        val tag = p.createElement(ElementKind.TAG, Bodies.tag(Tag(0, "it-tag-${System.currentTimeMillis()}", color = "#ff0000", isInboxTag = true), true), Tag.serializer())
        val child = p.createElement(ElementKind.TAG, Bodies.tag(Tag(0, "it-child-${System.currentTimeMillis()}", parent = tag.id), true), Tag.serializer())
        val tags = p.tags()
        assertTrue(tags.any { it.id == child.id && it.parent == tag.id })
        val renamed = p.updateElement(ElementKind.TAG, tag.id, Bodies.tag(tag.copy(name = tag.name + "-x"), false), Tag.serializer())
        assertEquals(tag.name + "-x", renamed.name)
        p.correspondents(); p.documentTypes(); p.storagePaths(); p.customFields(); p.users(); p.groups(); p.savedViews()
        println("config: ${p.config()} remote: ${runCatching { p.remoteVersion() }.getOrNull()}")

        // upload
        val uuid = p.upload(UploadRequest("it-test.pdf", "application/pdf", pdf("Hello Paper Droid ${System.currentTimeMillis()}").toRequestBody(), title = "IT Dokument", tags = listOf(tag.id), created = LocalDate.of(2024, 3, 1)))
        println("task uuid: $uuid")
        var docId: Int? = null
        for (i in 0 until 90) {
            val t = p.tasks().firstOrNull { it.taskId == uuid }
            if (t != null && !t.status.isActive) {
                println("task: $t")
                assertEquals(TaskStatus.SUCCESS, t.status)
                docId = t.relatedDocument
                break
            }
            delay(2000)
        }
        assertNotNull("upload not processed", docId)
        val id = docId!!

        // list with filter (tags + title search) and ordering
        val f = FilterState(tags = TagFilter.AllOf(listOf(tag.id), emptyList()), searchText = "IT Dok", searchMode = SearchMode.TITLE, sorting = Sorting(SortField.CREATED, true))
        val list = p.documents(p.documentsUrl(RuleQuery.toQuery(f.rules(client.features)), ordering = f.sorting.ordering()))
        println("filtered list: ${list.count}")
        assertTrue(list.results.any { it.id == id })
        assertNotNull(list.results.first { it.id == id }.permissions)

        // custom field query against server (no fields → just must not 400)
        val cfq = FilterState(customField = CustomFieldQuery.parse("""["AND",[[1,"exists","true"]]]"""))
        runCatching { p.documents(p.documentsUrl(RuleQuery.toQuery(cfq.rules(client.features)))) }.onFailure { println("cfq: $it") }

        // detail, patch, inbox removal
        val doc = p.document(id)!!
        assertEquals(LocalDate.of(2024, 3, 1), doc.created)
        println("doc: versions=${doc.versions?.size} archive=${doc.archivedFileName} notes=${doc.notes}")
        val patched = p.updateDocument(doc.copy(title = "IT umbenannt", tags = emptyList(), asn = p.nextAsn()), doc.permissions ?: Permissions())
        assertEquals("IT umbenannt", patched.title)
        assertTrue(patched.tags.isEmpty())
        assertNotNull(patched.asn)
        assertEquals(id, p.documentByAsn(patched.asn!!)?.id)

        // notes
        val notes = p.addNote(id, "Hallo Notiz")
        assertEquals(1, notes.size)
        assertEquals(0, p.deleteNote(id, notes[0].id).size)

        // files
        val tmp = File.createTempFile("paperdroid", ".pdf")
        val r = p.download(p.fileUrl(patched, original = false), tmp)
        println("download: $r size=${tmp.length()}")
        assertTrue(r is DownloadResult.Downloaded)
        val etag = (r as DownloadResult.Downloaded).etag
        if (etag != null) assertEquals(DownloadResult.NotModified, p.download(p.fileUrl(patched, original = false), tmp, etag))
        p.metadata(id); p.suggestions(id)

        // share links
        val link = p.createShareLink(id, null, patched.hasArchive)
        assertTrue(p.shareLinks(id).any { it.id == link.id })
        p.deleteShareLink(link.id)

        // saved view round trip
        val sv = p.createElement(ElementKind.SAVED_VIEW, Bodies.savedView(SavedView(0, "IT View", false, true, "created", true, f.rules(client.features)), true), SavedView.serializer())
        val back = FilterState.fromRules(sv.filterRules, sv.sortField, sv.sortReverse, sv.id)
        assertTrue(back.sameFilter(f.copy(savedView = sv.id)))
        p.deleteElement(ElementKind.SAVED_VIEW, sv.id)

        // delete → trash → restore → delete → empty
        p.deleteDocument(id)
        assertEquals(null, p.document(id))
        assertTrue(p.trash().any { it.id == id })
        p.trashAction("restore", listOf(id))
        assertNotNull(p.document(id))
        p.deleteDocument(id)
        p.trashAction("empty", listOf(id))

        // tasks ack, cleanup tags
        p.tasks().filter { !it.status.isActive }.map { it.id }.takeIf { it.isNotEmpty() }?.let { p.acknowledgeTasks(it) }
        p.deleteElement(ElementKind.TAG, child.id)
        p.deleteElement(ElementKind.TAG, renamed.id)
        println("OK")
    }

}
