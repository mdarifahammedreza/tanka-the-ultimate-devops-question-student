import { GraphQLError, Kind } from 'graphql';

export const MAX_DEPTH = 6;

function depthOf(node, fragments, seen) {
  if (!node.selectionSet) return 0;
  let max = 0;
  for (const sel of node.selectionSet.selections) {
    let d;
    if (sel.kind === Kind.FRAGMENT_SPREAD) {
      const frag = fragments.get(sel.name.value);
      // A cyclic or unknown fragment is reported by the standard rules; do not recurse into it.
      d = frag && !seen.has(frag.name.value) ? depthOf(frag, fragments, new Set(seen).add(frag.name.value)) : 0;
    } else {
      d = (sel.kind === Kind.FIELD ? 1 : 0) + depthOf(sel, fragments, seen);
    }
    max = Math.max(max, d);
  }
  return max;
}

// Linear in document size; rejects deeply nested queries before any resolver runs.
export function depthLimitRule(maxDepth = MAX_DEPTH) {
  return (context) => ({
    Document(doc) {
      const fragments = new Map(
        doc.definitions.filter((d) => d.kind === Kind.FRAGMENT_DEFINITION).map((d) => [d.name.value, d]),
      );
      for (const def of doc.definitions) {
        if (def.kind !== Kind.OPERATION_DEFINITION) continue;
        if (depthOf(def, fragments, new Set()) > maxDepth) {
          context.reportError(new GraphQLError(`query is too deep (max depth ${maxDepth})`, { nodes: [def] }));
        }
      }
    },
  });
}
