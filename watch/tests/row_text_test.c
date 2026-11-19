// What a notification list row says: closed stacks read as the app, rows inside a stack keep their own titles.
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include "../src/ui/window_notification/row_text.c"

static void expect(const RowText text, const char* title, const char* subtitle)
{
    assert(strcmp(text.title, title) == 0);
    if (subtitle == NULL)
    {
        assert(text.subtitle == NULL);
    }
    else
    {
        assert(text.subtitle != NULL && strcmp(text.subtitle, subtitle) == 0);
    }
}

int main(void)
{
    // Closed stack: the app, with its newest notification's title underneath.
    expect(row_text(ROW_STACK, false, 0, "YNAB", "Overspending", "4 categories"), "YNAB", "Overspending");
    expect(row_text(ROW_STACK, false, 7, "Todoist", "Buy milk", "Due now"), "Todoist", "Buy milk");
    // Newest notification without a title: its text instead.
    expect(row_text(ROW_STACK, false, 0, "YNAB", "", "4 categories"), "YNAB", "4 categories");

    // Inside an open stack: always the notification's own title, even with the generic icon.
    expect(row_text(ROW_ITEM, true, 0, "YNAB", "Overspending", "4 categories"), "Overspending", "4 categories");
    expect(row_text(ROW_ITEM, true, 7, "Todoist", "Buy milk", "Due now"), "Buy milk", "Due now");

    // Unstacked with the generic icon: PebbleOS titles it with the app name.
    expect(row_text(ROW_ITEM, false, 0, "YNAB", "Overspending", "4 categories"), "YNAB", "4 categories");
    // Unstacked with a specific icon: its own title.
    expect(row_text(ROW_ITEM, false, 7, "Todoist", "Buy milk", "Due now"), "Buy milk", "Due now");
    // Generic icon without an app name: its own title.
    expect(row_text(ROW_ITEM, false, 0, "", "Overspending", "4 categories"), "Overspending", "4 categories");

    // Empty title: the text moves up, or "[Empty]" when there is none.
    expect(row_text(ROW_ITEM, true, 0, "YNAB", "", "4 categories"), "4 categories", NULL);
    expect(row_text(ROW_ITEM, true, 7, "Todoist", "", ""), "[Empty]", NULL);

    puts("row text tests passed");
    return 0;
}
