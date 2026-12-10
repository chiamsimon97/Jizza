package com.jizza.platform.usecase.modules;

/** The components a page is built from, as told to the model (chat tool and Describe a page). */
final class PageCatalogue {

  private PageCatalogue() {}

  static final String TEXT = """
      A page definition is {"components":[...], "filters":[{"field","label"}]}. Every component is
      {"id", "kind", "variant", "title", "width" (1-12 columns; rows fill left to right), "source",
      "fields":[{"field","label","format","slot"}], "helpers", "options", "actions":[...]}.
      ids: 1-40 letters, digits, - or _ and unique on the page (actions too).

      source (only for parts that show rows): {"kind":"mcp","serverId","tool","args":{},"path"} for a
      connector tool that only reads, {"kind":"records","recordTypeId"} for a list Jizza keeps.
      "path" picks the list inside the tool's answer (such as "data.holdings"); leave it out when the
      answer is the list itself. "args" are the tool's inputs, fixed values or {{ filter.field }}.

      kinds (variant choices in brackets) and their options:
      - table [compact|comfortable|striped|borderless], list [plain|avatar|badge|two-line|timeline],
        cards [tile|media|stat|compact]: rows. helpers {"search":true, "filters":[field],
        "groupBy":field, "sort":{"field","dir":"asc|desc"}, "views":["table","cards","kanban"],
        "select":true for bulk buttons}. Cards and lists use field "slot": title|subtitle|value|badge|image.
      - kanban [plain|counts]: options.statusField; options.moveActionId names a row action whose
        inputs use {{ form.to }} (the column the card is dropped on).
      - calendar [agenda|month]: options.dateField. tree [indented|outline]: options.idField, parentField.
      - detail [two-column|sections|single], keyvalue [plain|boxed]: one record; options.follow = the
        id of a table/list/cards part whose picked row it shows.
      - stat [number|ring|meter]: options.measure count|sum|avg|min|max|latest, options.valueField,
        options.format, options.currency, options.target (ring/meter), options.caption.
      - chart [bar|hbar|line|area|donut]: options.xField (labels), options.measure, options.valueField,
        options.format. Clicking a part narrows the whole page to it.
      - alert [info|warning|danger|success]: shows only when rows match options.whenField,
        options.whenOp lt|gt|eq|ne|empty|contains, options.whenValue; options.body may use {{count}}.
      - form [single|steps|inline]: no source; fields are the questions; options.required [field],
        options.choices {field:[values]}; one action with "on":"submit" that sends {{ form.field }}.
      - button [primary|secondary|danger]: one action with "on":"button".
      - filterbar [chips|dropdowns]: fields to narrow the page by. text [plain|callout]: options.body.
        section [plain|card]: a heading.
      formats: text, number, money, percent, date, datetime, relative, boolean, url, email, badge, image.

      actions: {"id","label","on":"row|header|submit|bulk|button","style":"primary|secondary|danger",
      "confirm":true,"confirmText","successMessage","target","inputs","after":["refresh","toast","reset"]}.
      target: {"kind":"mcp","serverId","tool"} (a connector tool), {"kind":"workflow","workflowId"},
      {"kind":"record","recordTypeId","op":"create|update|delete"}. inputs map each input the tool
      takes to "{{ row.field }}", "{{ form.field }}", "{{ filter.field }}" or a fixed value. confirmText
      may use the same, such as "Sell {{ row.symbol }}?". Anything that changes something outside
      Jizza always asks the person to confirm, whatever "confirm" says.""";
}
