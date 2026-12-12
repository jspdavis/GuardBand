package com.example.guardband.ui.contacts

import com.example.guardband.data.model.EmergencyContact
import com.example.guardband.data.repository.BandContactsCopy
import com.example.guardband.data.repository.ContactError
import com.example.guardband.data.repository.SafetyContactRules
import com.example.guardband.testing.FakeBandRepository
import com.example.guardband.testing.FakeContactRepository
import com.example.guardband.testing.FakePhoneRepository
import com.example.guardband.testing.MainDispatcherRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Safety tab logic (2026-12-09): up to three contacts, the picker, the
 * editor, the reasons the add buttons are off and the rows' "not texted".
 *
 * No Robolectric: nothing here reaches `android.util.Patterns`, because the
 * contact rules are pure Kotlin.
 */
class ContactsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val valid = EmergencyContact(name = "Jordan Lee", phone = "09171234567")

    private fun contact(id: String, phone: String, name: String = "Contact $id") =
        EmergencyContact(id = id, name = name, phone = phone)

    /** Three texted contacts. */
    private val three = listOf(
        contact("a", "+639171234561"),
        contact("b", "+639171234562"),
        contact("c", "+639171234563")
    )

    private fun viewModel(
        repository: FakeContactRepository,
        bands: FakeBandRepository = FakeBandRepository(),
        phones: FakePhoneRepository = FakePhoneRepository()
    ) = ContactsViewModel(repository, bands, phones)

    // ── Reads ─────────────────────────────────────────────────────────────────

    @Test
    fun `the observed list reaches the state and clears loading`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        val vm = viewModel(repository)

        val state = vm.uiState.first { !it.isLoading }

        assertEquals(1, state.contacts.size)
        assertEquals(1, state.count)
        assertFalse(state.loadFailed)
    }

    @Test
    fun `a failed read keeps the last good list on screen`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        repository.observeResult = Result.failure(ContactError.Network)
        // Nudge the flow so the failure is emitted to the collector.
        repository.addContact(valid)

        val state = vm.uiState.first { it.loadFailed }
        // Stale contacts are more use in an emergency than none.
        assertEquals(1, state.contacts.size)
        assertFalse(state.showEmpty)
    }

    @Test
    fun `a failed read is reported with the mapped message, never the exception text`() = runTest {
        val repository = FakeContactRepository(emptyList())
            .also { it.observeResult = Result.failure(ContactError.PermissionDenied) }

        val vm = viewModel(repository)

        assertEquals(ContactsViewModel.MSG_REFUSED, firstMessage(vm))
    }

    @Test
    fun `the empty state is not shown while the first read is still running`() = runTest {
        val vm = viewModel(FakeContactRepository(emptyList()))

        assertFalse(ContactsUiState(isLoading = true).showEmpty)
        assertTrue(vm.uiState.first { !it.isLoading }.showEmpty)
    }

    @Test
    fun `the rows are the stored list in order, each with its reason when not texted`() = runTest {
        val stored = listOf(
            contact("a", "+639171234561"),
            contact("b", "+6322345678"),        // a Manila landline
            contact("c", "09171234561"),        // the same number as a, another spelling
            contact("d", "+639171234564", name = " "),
            contact("e", "+639171234565"),
            contact("f", "+639171234566"),
            contact("g", "+639171234567")       // the band already has three
        )
        val vm = viewModel(FakeContactRepository(stored))

        val rows = vm.uiState.first { !it.isLoading }.rows

        assertEquals(stored.map { it.id }, rows.map { it.contact.id })
        assertEquals(
            listOf(
                null,
                BandContactsCopy.NotTexted.NOT_PH_MOBILE,
                BandContactsCopy.NotTexted.DUPLICATE,
                BandContactsCopy.NotTexted.NAME_INVALID,
                null,
                null,
                BandContactsCopy.NotTexted.OVER_LIMIT
            ),
            rows.map { it.notTexted }
        )
    }

    // ── Not on a band yet ─────────────────────────────────────────────────────

    @Test
    fun `an account that wears no band sees the not-on-a-band line`() = runTest {
        val vm = viewModel(FakeContactRepository(emptyList()), FakeBandRepository(emptyList()))

        assertTrue(vm.uiState.first { it.wearsBand != null }.showNoBand)
    }

    @Test
    fun `a guardian with only a Circle's band still sees it, a wearer does not`() = runTest {
        val bands = FakeBandRepository(listOf(FakeBandRepository.watcher("bandW0001")))
        val vm = viewModel(FakeContactRepository(emptyList()), bands)
        assertTrue(vm.uiState.first { it.wearsBand != null }.showNoBand)

        bands.bands.value = listOf(FakeBandRepository.wearer("bandW0002"))

        assertFalse(vm.uiState.first { it.wearsBand == true }.showNoBand)
    }

    @Test
    fun `the line waits for the bands to be read`() {
        assertFalse(ContactsUiState().showNoBand)
    }

    // ── The add buttons ───────────────────────────────────────────────────────

    @Test
    fun `Type a number opens the editor with no contact`() = runTest {
        val vm = viewModel(FakeContactRepository(FakeContactRepository.oneContact()))
        vm.uiState.first { !it.isLoading }

        vm.onTypeClicked()

        assertEquals(ContactsEvent.ShowContactEditor(null), vm.events.first())
    }

    @Test
    fun `Pick from contacts launches the picker`() = runTest {
        val vm = viewModel(FakeContactRepository(emptyList()))
        vm.uiState.first { !it.isLoading }

        vm.onPickClicked()

        assertEquals(ContactsEvent.LaunchContactPicker, vm.events.first())
    }

    @Test
    fun `at three contacts both buttons are refused with the reason`() = runTest {
        val vm = viewModel(FakeContactRepository(three))
        val state = vm.uiState.first { !it.isLoading }
        assertFalse(state.canAdd)
        assertEquals(AddBlock.Full, state.addBlock)

        vm.onTypeClicked()
        assertEquals(ContactsViewModel.MSG_CONTACTS_FULL, firstMessage(vm))
        vm.onPickClicked()
        assertEquals(ContactsViewModel.MSG_CONTACTS_FULL, firstMessage(vm))
    }

    @Test
    fun `the cap counts a stored contact the band does not text`() = runTest {
        val stored = three.dropLast(1) + contact("c", "+6322345678")
        val vm = viewModel(FakeContactRepository(stored))

        val state = vm.uiState.first { !it.isLoading }

        assertEquals(AddBlock.FullWithUntexted, state.addBlock)
        assertTrue(state.hasFlagged)
    }

    @Test
    fun `over the cap says how many to remove, and keeps every contact`() {
        val five = three + contact("d", "+639171234564") + contact("e", "+639171234565")

        assertEquals(AddBlock.OverCap(toRemove = 3), AddBlock.of(five))
        assertEquals(AddBlock.OverCap(toRemove = 2), AddBlock.of(five.take(4)))
        assertEquals(5, ContactsUiState(contacts = five).rows.size)
    }

    @Test
    fun `below the cap the buttons are live once loaded and idle`() {
        assertNull(AddBlock.of(three.take(2)))
        assertTrue(ContactsUiState(contacts = three.take(2)).canAdd)
        assertFalse(ContactsUiState(isLoading = true).canAdd)
        assertFalse(ContactsUiState(isMutating = true).canAdd)
    }

    // ── The picker ────────────────────────────────────────────────────────────

    @Test
    fun `a picked Philippine mobile opens the editor in its stored form, as a new contact`() = runTest {
        val vm = viewModel(FakeContactRepository(emptyList()))
        vm.uiState.first { !it.isLoading }

        vm.onContactPicked(" Ana Cruz ", "0917 123 4567")

        assertEquals(
            ContactsEvent.ShowContactEditor(EmergencyContact(name = "Ana Cruz", phone = "+639171234567")),
            vm.events.first()
        )
    }

    @Test
    fun `a picked number from abroad opens the editor as the phone had it, to be fixed`() = runTest {
        val vm = viewModel(FakeContactRepository(emptyList()))
        vm.uiState.first { !it.isLoading }

        vm.onContactPicked("Sam", " +1 202 555 0123 ")

        val event = vm.events.first() as ContactsEvent.ShowContactEditor
        assertEquals("+1 202 555 0123", event.contact?.phone)
        assertEquals("", event.contact?.id)
    }

    @Test
    fun `a picked contact with no number says so, and backing out says nothing`() = runTest {
        val vm = viewModel(FakeContactRepository(emptyList()))
        vm.uiState.first { !it.isLoading }

        vm.onContactPicked(null, null)
        vm.onContactPicked("Sam", "  ")

        assertEquals(ContactsViewModel.MSG_PICKED_NO_NUMBER, firstMessage(vm))
    }

    @Test
    fun `no picker app and an unreadable pick each have their own message`() = runTest {
        val vm = viewModel(FakeContactRepository(emptyList()))
        vm.uiState.first { !it.isLoading }

        vm.onPickerUnavailable()
        assertEquals(ContactsViewModel.MSG_NO_PICKER, firstMessage(vm))
        vm.onPickFailed()
        assertEquals(ContactsViewModel.MSG_PICK_FAILED, firstMessage(vm))
    }

    // ── Saving a new contact ──────────────────────────────────────────────────

    @Test
    fun `submitting a new contact adds it and confirms`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("", "Jordan Lee", "09171234567")

        assertEquals(ContactsViewModel.MSG_CONTACT_ADDED, firstMessage(vm))
        assertEquals(1, repository.added.size)
        assertEquals(0, repository.updated.size)
        // Stored in its one form, with no relationship.
        val saved = repository.stored.last()
        assertEquals("+639171234567", saved.phone)
        assertEquals("", saved.relationship)
    }

    @Test
    fun `the phone is handed to the repository as typed`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("", "Jordan Lee", "0917 123 4567")
        firstMessage(vm)

        // Normalising is the repository's job and only its job.
        assertEquals("0917 123 4567", repository.added.single().phone)
    }

    @Test
    fun `an invalid phone is refused before the repository is called`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("", "Jordan Lee", "0912")
        assertEquals(ContactsViewModel.MSG_PHONE_INVALID, firstMessage(vm))
        vm.onEditorSubmitted("", "Jordan Lee", "+12025550123")
        assertEquals(ContactsViewModel.MSG_PHONE_INVALID, firstMessage(vm))

        assertEquals(0, repository.added.size)
    }

    @Test
    fun `a blank or over-long name is refused before the repository is called`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("", "   ", "09171234567")
        assertEquals(ContactsViewModel.MSG_NAME_INVALID, firstMessage(vm))
        vm.onEditorSubmitted("", "a".repeat(SafetyContactRules.MAX_NAME_LENGTH + 1), "09171234567")
        assertEquals(ContactsViewModel.MSG_NAME_TOO_LONG, firstMessage(vm))

        assertEquals(0, repository.added.size)
    }

    @Test
    fun `a number already on the list is refused in any spelling`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact()) // +639171234560
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("", "Someone Else", "0917-123-4560")

        assertEquals(ContactsViewModel.MSG_DUPLICATE, firstMessage(vm))
        assertEquals(0, repository.added.size)
    }

    @Test
    fun `a fourth contact is refused before the repository is called`() = runTest {
        val repository = FakeContactRepository(three)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("", "Jordan Lee", "09181234567")

        assertEquals(ContactsViewModel.MSG_CONTACTS_FULL, firstMessage(vm))
        assertEquals(0, repository.added.size)
    }

    @Test
    fun `the repository's cap and duplicate refusals are worded as such`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        repository.addResult = Result.failure(ContactError.MaximumContacts)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("", "Jordan Lee", "09171234567")
        assertEquals(ContactsViewModel.MSG_CONTACTS_FULL, firstMessage(vm))

        repository.addResult = Result.failure(ContactError.Duplicate)
        vm.onEditorSubmitted("", "Jordan Lee", "09171234567")
        assertEquals(ContactsViewModel.MSG_DUPLICATE, firstMessage(vm))
    }

    @Test
    fun `a write that does not land in time may still save, and says so`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        repository.addResult = Result.failure(ContactError.Unconfirmed)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("", "Jordan Lee", "09171234567")

        assertEquals(ContactsViewModel.MSG_UNCONFIRMED, firstMessage(vm))
    }

    // ── Add from your Circle (Stitch, 2026-12-12) ───────────────────────────────

    private fun pick(uid: String, phone: String, name: String = "Guardian $uid") = CircleCandidate(uid, name, phone)

    private suspend fun messages(vm: ContactsViewModel, count: Int): List<String> =
        vm.events.take(count).toList().map { (it as ContactsEvent.ShowMessage).text }

    @Test
    fun `picked guardians are all saved as they are, with one message`() = runTest {
        val repository = FakeContactRepository(emptyList())
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onCircleMembersPicked(listOf(pick("g1", "+639171234561", "Ana"), pick("g2", "+639171234562", "Ben")))

        assertEquals(ContactsViewModel.msgContactsAdded(2), firstMessage(vm))
        assertEquals(listOf("Ana" to "+639171234561", "Ben" to "+639171234562"), repository.added.map { it.name to it.phone })
        assertFalse(vm.uiState.value.isMutating)
    }

    @Test
    fun `one picked guardian says Contact added`() = runTest {
        val repository = FakeContactRepository(emptyList())
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onCircleMembersPicked(listOf(pick("g1", "+639171234561")))

        assertEquals(ContactsViewModel.MSG_CONTACT_ADDED, firstMessage(vm))
        assertEquals(1, repository.added.size)
    }

    @Test
    fun `a pick already on the list stops the rest, and what was saved stays`() = runTest {
        val repository = FakeContactRepository(listOf(contact("a", "+639171234561")))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onCircleMembersPicked(
            listOf(pick("g2", "+639171234562"), pick("g1", "09171234561"), pick("g3", "+639171234563"))
        )

        assertEquals(listOf(ContactsViewModel.MSG_CONTACT_ADDED, ContactsViewModel.MSG_DUPLICATE), messages(vm, 2))
        assertEquals(listOf("+639171234562"), repository.added.map { it.phone })
    }

    @Test
    fun `picks past the third contact are refused with the cap's reason`() = runTest {
        val repository = FakeContactRepository(three.take(2))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onCircleMembersPicked(listOf(pick("g4", "+639171234564"), pick("g5", "+639171234565")))

        assertEquals(listOf(ContactsViewModel.MSG_CONTACT_ADDED, ContactsViewModel.MSG_CONTACTS_FULL), messages(vm, 2))
        assertEquals(1, repository.added.size)
    }

    @Test
    fun `a failed write stops the rest and is worded by its error`() = runTest {
        val repository = FakeContactRepository(emptyList())
        repository.addResult = Result.failure(ContactError.Unconfirmed)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onCircleMembersPicked(listOf(pick("g1", "+639171234561"), pick("g2", "+639171234562")))

        assertEquals(ContactsViewModel.MSG_UNCONFIRMED, firstMessage(vm))
        assertFalse(vm.uiState.value.isMutating)
    }

    @Test
    fun `the account's own number is never picked into the list`() = runTest {
        val repository = FakeContactRepository()
        val vm = viewModel(repository, phones = FakePhoneRepository(stored = "+639171234567"))
        vm.uiState.first { !it.isLoading && it.ownPhone != null }

        vm.onCircleMembersPicked(listOf(pick("g1", "+639171234567")))

        assertEquals(ContactsViewModel.MSG_SELF_PHONE, firstMessage(vm))
        assertTrue(repository.added.isEmpty())
    }

    // ── A refused rewrite ─────────────────────────────────────────────────────

    @Test
    fun `a refused rewrite with a flagged row points at that row`() = runTest {
        val repository = FakeContactRepository(listOf(contact("a", "+639171234561"), contact("b", "+6322345678")))
        repository.addResult = Result.failure(ContactError.PermissionDenied)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("", "Jordan Lee", "09171234567")

        assertEquals(ContactsViewModel.MSG_LIST_REFUSED, firstMessage(vm))
    }

    @Test
    fun `a refused rewrite with nothing flagged is a plain refusal`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        repository.deleteResult = Result.failure(ContactError.PermissionDenied)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onDeleteConfirmed("seed-0")

        assertEquals(ContactsViewModel.MSG_REFUSED, firstMessage(vm))
    }

    @Test
    fun `the flagged row can be deleted, which is the way out`() = runTest {
        val repository = FakeContactRepository(listOf(contact("a", "+639171234561"), contact("b", "+6322345678")))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onDeleteConfirmed("b")

        assertEquals(ContactsViewModel.MSG_CONTACT_DELETED, firstMessage(vm))
        assertFalse(vm.uiState.first { it.contacts.size == 1 }.hasFlagged)
    }

    // ── Edit ──────────────────────────────────────────────────────────────────

    @Test
    fun `a tap on a row opens the editor on that contact`() = runTest {
        val stored = valid.copy(id = "c-1")
        val vm = viewModel(FakeContactRepository(listOf(stored)))
        vm.uiState.first { !it.isLoading }

        vm.onEditClicked(stored)

        assertEquals(ContactsEvent.ShowContactEditor(stored), vm.events.first())
    }

    @Test
    fun `submitting with an id updates instead of adding`() = runTest {
        val repository = FakeContactRepository(listOf(valid.copy(id = "c-1")))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("c-1", "Morgan Smith", "09181234568")

        assertEquals(ContactsViewModel.MSG_CONTACT_SAVED, firstMessage(vm))
        assertEquals(0, repository.added.size)
        assertEquals("Morgan Smith", repository.updated.single().name)
    }

    @Test
    fun `a contact keeps its own number when edited`() = runTest {
        val repository = FakeContactRepository(three)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("b", "New Name", "0917 123 4562")

        assertEquals(ContactsViewModel.MSG_CONTACT_SAVED, firstMessage(vm))
    }

    @Test
    fun `an edit is allowed over the cap`() = runTest {
        val four = three + contact("d", "+639171234564")
        val repository = FakeContactRepository(four)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditClicked(four[3])
        assertEquals(ContactsEvent.ShowContactEditor(four[3]), vm.events.first())
        vm.onEditorSubmitted("d", "Fixed Name", "09171234564")

        assertEquals(ContactsViewModel.MSG_CONTACT_SAVED, firstMessage(vm))
        assertEquals(4, repository.stored.size)
    }

    @Test
    fun `editing a contact that is gone says so`() = runTest {
        val repository = FakeContactRepository(listOf(valid.copy(id = "c-1")))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("c-gone", "Morgan Smith", "09181234568")

        assertEquals(ContactsViewModel.MSG_CONTACT_GONE, firstMessage(vm))
    }

    // ── Delete ────────────────────────────────────────────────────────────────

    @Test
    fun `deleting one of several works and confirms`() = runTest {
        val repository = FakeContactRepository(
            FakeContactRepository.oneContact() + valid.copy(id = "extra")
        )
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onDeleteConfirmed("extra")

        assertEquals(ContactsViewModel.MSG_CONTACT_DELETED, firstMessage(vm))
        assertEquals(1, repository.stored.size)
    }

    @Test
    fun `the last contact can be deleted, leaving the list empty`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onDeleteConfirmed("seed-0")

        assertEquals(ContactsViewModel.MSG_CONTACT_DELETED, firstMessage(vm))
        assertTrue(repository.stored.isEmpty())
        assertTrue(vm.uiState.first { it.contacts.isEmpty() }.showEmpty)
    }

    @Test
    fun `deleting at the cap turns the buttons back on`() = runTest {
        val vm = viewModel(FakeContactRepository(three))
        assertFalse(vm.uiState.first { !it.isLoading }.canAdd)

        vm.onDeleteConfirmed("a")

        assertTrue(vm.uiState.first { it.contacts.size == 2 && !it.isMutating }.canAdd)
    }

    @Test
    fun `a delete failure is mapped, never shown as exception text`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        repository.deleteResult = Result.failure(ContactError.Network)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onDeleteConfirmed("seed-0")

        assertEquals(ContactsViewModel.MSG_NO_CONNECTION, firstMessage(vm))
    }

    @Test
    fun `an unmapped failure falls back to the generic message, never the code`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        repository.deleteResult = Result.failure(ContactError.Unknown(-99))
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onDeleteConfirmed("seed-0")

        assertEquals(ContactsViewModel.MSG_GENERIC_FAILURE, firstMessage(vm))
    }

    @Test
    fun `a lost session is reported as such`() = runTest {
        val repository = FakeContactRepository(FakeContactRepository.oneContact())
        repository.deleteResult = Result.failure(ContactError.NotSignedIn)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onDeleteConfirmed("seed-0")

        assertEquals(ContactsViewModel.MSG_SESSION_EXPIRED, firstMessage(vm))
    }

    private suspend fun firstMessage(vm: ContactsViewModel): String =
        (vm.events.first() as ContactsEvent.ShowMessage).text

    // ── The account's own number (2026-12-10) ──────────────────────────────────

    @Test
    fun `the account's own number is refused before the repository is called`() = runTest {
        val repository = FakeContactRepository()
        val vm = viewModel(repository, phones = FakePhoneRepository(stored = "+639171234567"))
        vm.uiState.first { !it.isLoading && it.ownPhone != null }

        vm.onEditorSubmitted("", "Me", "0917 123 4567")

        assertEquals(ContactsViewModel.MSG_SELF_PHONE, firstMessage(vm))
        assertEquals(0, repository.added.size)
    }

    @Test
    fun `the repository's own-number refusal is worded the same`() = runTest {
        val repository = FakeContactRepository()
        repository.addResult = Result.failure(ContactError.SelfPhone)
        val vm = viewModel(repository)
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("", "Me", "09171234567")

        assertEquals(ContactsViewModel.MSG_SELF_PHONE, firstMessage(vm))
    }

    @Test
    fun `with no number of its own any valid number is accepted`() = runTest {
        val repository = FakeContactRepository()
        val vm = viewModel(repository, phones = FakePhoneRepository(stored = null))
        vm.uiState.first { !it.isLoading }

        vm.onEditorSubmitted("", "Ana", "09171234567")

        assertEquals(ContactsViewModel.MSG_CONTACT_ADDED, firstMessage(vm))
    }
}
