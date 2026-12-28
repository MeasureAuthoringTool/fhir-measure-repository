.PHONY: build-and-test format

build-and-test:
	./mvnw verify

format:
	./mvnw fmt:format
