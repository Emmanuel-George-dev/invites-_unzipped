import { Link } from "wouter";
import { Compass } from "lucide-react";
import { EmptyState } from "@/components/common";

export default function NotFound() {
  return (
    <div className="pt-6">
      <EmptyState icon={Compass} title="Page not found" body="This screen does not exist. The Run tab is one tap away.">
        <Link href="/" className="text-sm font-semibold text-primary">
          Back to Run
        </Link>
      </EmptyState>
    </div>
  );
}
