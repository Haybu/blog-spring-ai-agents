package io.agilehandy.blog;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import jakarta.annotation.Nullable;

public record State(@Nullable @JsonPropertyDescription("the design and clean architecture") String architecture
        , @Nullable @JsonPropertyDescription("the implementation of a production-ready Python code") String implementation
        , @Nullable @JsonPropertyDescription("the review of the code to ensure reliability and clean standards") String review){
}
