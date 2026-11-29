package sync

import "testing"

func TestCategoryRegisteredInPullAndPush(t *testing.T) {
	if entityTables["category"] != "categories" {
		t.Fatalf("entityTables[category] = %q", entityTables["category"])
	}
	changes := buildChanges([]changeItem{{
		payload: CategoryChange{ID: "00000000-0000-4000-8000-000000000001", Name: "Кофе", Type: "expense"},
	}})
	if len(changes.Categories) != 1 || changes.Categories[0].Name != "Кофе" {
		t.Fatalf("unexpected categories: %+v", changes.Categories)
	}
}

func TestEmptyChangesIncludesCategoriesArray(t *testing.T) {
	changes := emptyChanges()
	if changes.Categories == nil {
		t.Fatal("categories must be an empty array, not null")
	}
}
