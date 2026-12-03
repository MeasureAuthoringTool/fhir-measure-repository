# Unit testing guide

Name every unit test method in lower camelCase and describe the behavior under
test. Include the relevant condition or expected outcome, as in
`addsItemToEmptyCart`, rather than using a generic name like `testAdd`.

Structure each unit test into three sections. Label them with comments using
the language's comment syntax:

- **given**: Set up inputs, fixtures, and any mocks the test needs.
- **when**: Call the method or function under test.
- **then**: Assert the expected outcome.

Prefer expressive matchers that read like sentences. Use Hamcrest in Java
projects that already use it, or the equivalent in the project's test framework.
Do not add a dependency just to change assertion style.

```java
@Test
void addsItemToEmptyCart() {
    // given
    Cart cart = new Cart();
    Item item = new Item("example");

    // when
    cart.add(item);

    // then
    assertThat(cart.items(), contains(item));
}
```

## MVC tests

Every MVC test must include a standalone assertion to pass quality gates.
`MockMvc` checks such as `andExpect(...)` are useful, but they do not count
on their own. Keep those checks and use a matcher such as Hamcrest's
`assertThat(...)` to assert a meaningful result, such as a field in the
deserialized response body.
