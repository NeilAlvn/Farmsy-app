import Testing
@testable import Farmsy

struct AccessTests {
    @Test func membersAlwaysHaveTools() {
        #expect(Access.hasTools(member: true))
    }
    @Test func freeUsersHaveToolsOnlyWhenSwitchIsOn() {
        #expect(Access.hasTools(member: false) == Access.toolsFree)
    }
}
