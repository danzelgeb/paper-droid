package dev.danzel.paperdroid.model

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class ModelTest {
    @Test fun documentDecodesTolerantly() {
        val d = PaperlessJson.decodeFromString<Document>(
            """{"id":42,"title":"T","created":"2024-03-01T00:00:00+01:00","added":"2024-03-02T10:11:12.345+01:00",
               "modified":"2024-03-05T08:00:00Z","tags":[1,5],"notes":[3,4],"custom_fields":[{"field":4,"value":"EUR12.50"}],
               "versions":[{"id":42},{"id":50}],"unknown":"x"}"""
        )
        assertEquals(LocalDate.of(2024, 3, 1), d.created)
        assertEquals(2, d.notesCount)
        assertNull(d.inlineNotes)
        assertEquals(50, d.currentVersionId)
    }

    @Test fun inlineNotes() {
        val d = PaperlessJson.decodeFromString<Document>("""{"id":1,"notes":[{"id":5,"note":"x","user":{"id":2,"username":"anna"}}]}""")
        assertEquals("anna", d.inlineNotes!!.single().username)
        val n = PaperlessJson.decodeFromString<Note>("""{"id":5,"note":"x","user":3}""")
        assertEquals(3, n.userId)
    }

    @Test fun tagFlatten() {
        val tags = PaperlessJson.decodeFromString<List<Tag>>(
            """[{"id":1,"name":"a","children":[{"id":2,"name":"b","parent":1,"children":[{"id":3,"name":"c","parent":2}]}]},{"id":2,"name":"b","parent":1}]"""
        )
        assertEquals(listOf(1, 2, 3), Tag.flatten(tags).map { it.id })
    }

    @Test fun tagTextColor() {
        assertTrue(Tag(1, color = "#000000").textIsWhite)
        assertFalse(Tag(1, color = "#ffffff").textIsWhite)
    }

    @Test fun monetary() {
        assertEquals(Monetary("EUR", BigDecimal("12.50")), Monetary.parse("EUR12.50"))
        assertEquals(Monetary(null, BigDecimal("12.5")), Monetary.parse("12.5"))
        assertEquals("EUR12.50", Monetary("EUR", BigDecimal("12.5")).encode())
        assertNull(Monetary.parse("12,5"))
    }

    @Test fun exportFileName() {
        val d = Document(id = 1, title = "Rechnung: März/April", created = LocalDate.of(2024, 3, 1))
        assertEquals("2024-03-01 Strom AG Rechnung- März-April.pdf", ExportFileName.build(d, "Strom AG", "application/pdf"))
        val long = d.copy(title = "ä".repeat(300))
        assertTrue(ExportFileName.build(long, null, "application/pdf").toByteArray().size <= 255)
    }

    @Test fun permissions() {
        val me = User(2, groups = listOf(7))
        val perms = Permissions(change = PermissionSet(groups = listOf(7)))
        assertTrue(ObjectPermissions.canChange(me, 9, perms))
        assertFalse(ObjectPermissions.canChange(me, 9, Permissions()))
        assertTrue(ObjectPermissions.canChange(me, null, null))
        assertFalse(ObjectPermissions.canDelete(me, 9))
        val up = UserPermissions.parse(listOf("view_document", "change_documenttype", "bogus", "add_unknownthing"))
        assertTrue(up.test(PermissionOp.CHANGE, PermissionResource.DOCUMENT_TYPE))
        assertFalse(up.test(PermissionOp.ADD, PermissionResource.DOCUMENT))
    }

    @Test fun tasksBothShapes() {
        val old = PaperlessTask.parse(PaperlessJson.parseToJsonElement(
            """{"id":10,"task_id":"u","task_file_name":"scan.pdf","status":"FAILURE","result":"scan.pdf: Not consuming scan.pdf: It is a duplicate of Foo (#77).","acknowledged":false,"related_document":null}"""
        ))!!
        assertEquals(77, old.duplicateOf)
        assertEquals(TaskStatus.FAILURE, old.status)
        val new = PaperlessTask.parse(PaperlessJson.parseToJsonElement(
            """{"id":11,"task_id":"v","status":"started","input_data":{"filename":"a.pdf"},"result_data":{"document_id":"oops"},"related_document_ids":[42]}"""
        ))!!
        assertEquals("a.pdf", new.fileName)
        assertEquals(42, new.relatedDocument)
        assertTrue(new.status.isActive)
    }

    @Test fun uiSettings() {
        val s = PaperlessJson.decodeFromString<UiSettingsResponse>(
            """{"user":{"id":2,"username":"anna"},"settings":{"app_title":"Archiv","permissions":{"default_owner":null},"x":{"a":1,"b":2}},"permissions":["view_document"]}"""
        )
        assertEquals("Archiv", s.appTitle)
        assertEquals(Owner.None, s.defaultOwner)
        val merged = UiSettingsResponse.merge(s.settings, PaperlessJson.parseToJsonElement("""{"x":{"b":3}}""") as JsonObject)
        assertEquals("""{"a":1,"b":3}""", merged["x"].toString())
        assertEquals("Archiv", merged["app_title"].asStringOrNull)
    }

    @Test fun versionGates() {
        assertFalse(ServerFeatures(null, 9).nextAsnEndpoint)
        assertTrue(ServerFeatures(null, 10).tantivySimpleSearch)
        assertTrue(ServerFeatures(Version.parse("2.20.1"), 9).dateFilterModified)
        assertEquals(Version(3, 0, 0), Version.parse("v3.0"))
    }
}
